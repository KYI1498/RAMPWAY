package com.project.rampway.stowage.v74;

import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;

/** Current departure only. Confirmed on-board poses are immutable obstacles. */
final class RetainedPlacementPlanner {
    private final long deck;
    private final int stop;
    private final double maxKg;
    private final List<Vehicle> manifest;
    private final Map<Long, Car> fixed = new TreeMap<>();
    private final Set<Long> overdue = new HashSet<>();
    private final ObjectMapper json;
    private final JsonNode positions;
    private final FreeSpaceAccess.Gate gate = FreeSpaceAccess.Gate.defaultGate();
    private String failureReason = "현재 탐색에서 해를 찾지 못했습니다.";
    private Long lastUnloadVehicleId;
    private String lastUnloadPathStatus;
    private String lastPathFailure;

    String failureReason() { return failureReason; }

    RetainedPlacementPlanner(long deck, int stop, double maxKg, List<Vehicle> manifest,
                             JsonNode input, ObjectMapper json) {
        this.deck = deck; this.stop = stop; this.maxKg = maxKg;
        this.manifest = List.copyOf(manifest); this.json = json;
        this.positions = input.path("retainedPositions").deepCopy();
        for (var v : manifest) {
            var p = input.path("retainedPositions").path(Long.toString(v.id()));
            if (p.isMissingNode()) continue;
            check(p.path("deckId").asLong(-1) == deck && p.path("xMm").isNumber()
                    && p.path("yMm").isNumber() && p.path("rotationDeg").asInt(-1) == 0, "FIXED_POSITION");
            fixed.put(v.id(), car(v, p.path("xMm").asDouble() - 6400, p.path("yMm").asDouble()));
            for (var row : input.path("vehicles"))
                if (row.path("id").asLong() == v.id() && row.path("alightingStopOrder").asInt() <=
                        input.path("currentStopOrder").asInt()) overdue.add(v.id());
        }
        check(fixed.size() == input.path("retainedPositions").size(), "FIXED_SET");
    }

    private static void check(boolean ok, String reason) {
        if (!ok) throw new IllegalArgumentException(reason);
    }
    private static Car car(Vehicle v, double x, double z) { return new Car(v, x, z, 0, List.of()); }
    private boolean geometry(Car c, Collection<Car> live) {
        var v = c.v();
        if (!Double.isFinite(c.x()) || !Double.isFinite(c.z()) || c.left() < -5800 || c.right() > 5800
                || c.lo() < 6600 || c.hi() > 49600 || v.height() > 4500
                || (v.height() > 3000 && c.hi() > HeightZoneProfile.JOB.heightBoundaryMm)
                || (c.left() < 1400 && c.right() > -1400 && c.hi() > 41900)) return false;
        return live.stream().filter(o -> o.v().id() != v.id()).allMatch(o -> ZoneReplay.gap(c, o) >= 600);
    }
    private boolean path(Car c, Collection<Car> live, boolean entering, int sequence) {
        var search = FreeSpaceAccess.plan(stop, sequence, entering, c, gate, live, 5000, 30000);
        var proof = search.proof();
        if (proof == null) {
            lastPathFailure = search.status();
            return false;
        }
        FreeSpaceVerifier.verify(proof, stop, sequence, entering, c, gate, live);
        return true;
    }
    private double score(Collection<Car> cars) {
        double x = 0, z = 0;
        for (var c : cars) {
            x += c.v().kg() * c.x() / 1000;
            z += c.v().kg() * (c.z() - 28100) / 1000;
        }
        return Math.hypot(x / 6.4, z / 22.1);
    }
    private boolean capacity(Collection<Car> cars) {
        return Double.isFinite(maxKg) && maxKg > 0
                && cars.stream().mapToDouble(c -> c.v().kg()).sum() <= Math.min(175277, maxKg)
                && LoadingGroupPolicy.DEFAULT.allows(cars.stream().map(Car::v).toList());
    }
    private List<Car> candidates(Vehicle v, List<Car> live) {
        var xs = new TreeSet<Double>(); var zs = new TreeSet<Double>();
        double xmin = -5800 + v.width()/2d, xmax = 5800 - v.width()/2d;
        double zmin = 6600 + v.length()/2d, zmax = 49600 - v.length()/2d;
        if (xmin > xmax || zmin > zmax) return List.of();
        xs.add(xmin); xs.add(xmax); zs.add(zmin); zs.add(zmax);
        zs.add(28100d); zs.add(HeightZoneProfile.JOB.heightBoundaryMm - v.length()/2d);
        for (double x = Math.ceil(xmin/250)*250; x <= xmax; x += 250) xs.add(x);
        for (double z = Math.ceil(zmin/500)*500; z <= zmax; z += 500) zs.add(z);
        for (var c : live) {
            double dx = (v.width()+c.v().width())/2d + 600, dz = (v.length()+c.v().length())/2d + 600;
            xs.add(c.x()-dx); xs.add(c.x()+dx); zs.add(c.z()-dz); zs.add(c.z()+dz);
        }
        var result = new ArrayList<Car>();
        for (double x : xs) for (double z : zs) {
            var c = car(v, x, z);
            if (geometry(c, live)) result.add(c);
        }
        result.sort(Comparator.comparingDouble(c -> {
            var next = new ArrayList<>(live); next.add(c); return score(next);
        }));
        return result;
    }
    private boolean unloadable(List<Car> cars) {
        var live = new ArrayList<>(cars);
        // Check only vehicles due to leave at this stop. Retained vehicles stay on deck as obstacles.
        var off = cars.stream().filter(c -> overdue.contains(c.v().id()))
                .sorted(Comparator.comparingInt((Car c) -> c.v().exit()).thenComparingDouble(Car::z)).toList();
        int sequence = 0;
        for (var c : off) {
            if (!path(c, live, false, sequence++)) {
                lastUnloadVehicleId = c.v().id();
                lastUnloadPathStatus = lastPathFailure;
                return false;
            }
            live.remove(c);
        }
        return true;
    }
    List<Car> solve() {
        failureReason = "현재 탐색에서 해를 찾지 못했습니다.";
        lastUnloadVehicleId = null;
        lastUnloadPathStatus = null;
        var initial = new ArrayList<>(fixed.values());
        check(initial.stream().allMatch(c -> geometry(c, initial)) && capacity(initial), "INVALID_FIXED_STATE");
        var arrivals = manifest.stream().filter(v -> !fixed.containsKey(v.id()))
                .sorted(Comparator.comparingInt(Vehicle::exit).reversed()
                        .thenComparing(Comparator.comparingDouble(Vehicle::kg).reversed())
                        .thenComparingLong(Vehicle::id)).toList();
        List<List<Car>> beam = List.of(initial);
        for (var v : arrivals) {
            var next = new ArrayList<List<Car>>();
            for (var live : beam) {
                int accepted = 0;
                for (var c : candidates(v, live)) {
                    var n = new ArrayList<>(live); n.add(c);
                    if (!capacity(n) || !path(c, live, true, n.size()-1)) continue;
                    next.add(n);
                    if (++accepted >= 12) break;
                }
            }
            next.sort(Comparator.comparingDouble(this::score));
            beam = next.subList(0, Math.min(16, next.size()));
            if (beam.isEmpty()) return null;
        }
        for (var live : beam) if (unloadable(live)) return live;
        failureReason = "생성된 후보 모두 하선 경로 검증을 통과하지 못했습니다. 마지막 실패 차량 ID "
                + lastUnloadVehicleId + ", 경로 판정 " + lastUnloadPathStatus
                + ", 고정 차량 ID " + fixed.keySet() + "입니다.";
        return null;
    }
    JsonNode placements(List<Car> cars) {
        var rows = json.createArrayNode();
        int order = 0;
        for (var c : cars) {
            var row = rows.addObject().put("reservationVehicleId", c.v().id())
                    .put("deckId", deck).put("rotationDeg", 0)
                    .put("isFixed", fixed.containsKey(c.v().id())).put("loadingOrder", ++order);
            var original = positions.path(Long.toString(c.v().id()));
            if (fixed.containsKey(c.v().id())) {
                row.set("xMm", original.path("xMm"));
                row.set("yMm", original.path("yMm"));
            } else {
                row.put("xMm", c.x()+6400).put("yMm", c.z());
            }
        }
        return rows;
    }
    String validate(JsonNode rows) {
        try {
            if (!rows.isArray() || rows.size() != manifest.size()) return "INCOMPLETE_VEHICLE_SET";
            var byId = new HashMap<Long, Vehicle>(); manifest.forEach(v -> byId.put(v.id(), v));
            var seen = new HashSet<Long>(); var ordered = new TreeMap<Integer, Car>();
            for (var row : rows) {
                long id = row.path("reservationVehicleId").asLong(-1);
                var v = byId.get(id);
                if (v == null || !seen.add(id) || row.path("vesselDeckId").asLong(row.path("deckId").asLong(-1)) != deck
                        || !row.path("xMm").isNumber() || !row.path("yMm").isNumber()
                        || row.path("rotationDeg").asInt(-1) != 0) return "INVALID_PLACEMENT";
                var c = car(v, row.path("xMm").asDouble()-6400, row.path("yMm").asDouble());
                if (fixed.containsKey(id)) {
                    var original = positions.path(Long.toString(id));
                    if (!row.path("isFixed").asBoolean(false)
                            || row.path("xMm").decimalValue().compareTo(original.path("xMm").decimalValue()) != 0
                            || row.path("yMm").decimalValue().compareTo(original.path("yMm").decimalValue()) != 0)
                        return "FIXED_POSITION";
                } else {
                    int order = row.path("loadingOrder").asInt(-1);
                    if (order < 1 || ordered.put(order, c) != null) return "LOADING_ORDER";
                }
            }
            var live = new ArrayList<>(fixed.values());
            if (!live.stream().allMatch(c -> geometry(c, live))) return "INVALID_FIXED_STATE";
            int sequence = 0;
            for (var c : ordered.values()) {
                if (!geometry(c, live) || !path(c, live, true, sequence++)) return "BOARDING_PATH_OR_GEOMETRY";
                live.add(c);
            }
            if (!capacity(live)) return "WEIGHT_OR_GROUP";
            return unloadable(live) ? null : "UNLOADING_PATH_UNVERIFIED";
        } catch (IllegalArgumentException | IllegalStateException ex) { return "RETAINED_VALIDATION_FAILED"; }
    }
}
