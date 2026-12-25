package com.project.rampway.stowage.v74;

import java.util.*;

import static com.project.rampway.stowage.v74.ReservationWitness.Fixture;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/** Test-only fail-first extreme-point packer used to compare candidate generation strategies. */
final class Mixed30PackingDiagnostics {
    record MaxRectsResult(int placed, Long firstFailure, List<String> placements, List<String> residualShapes) { }
    record Result(Schedule schedule, FreeSpaceVoyage.Replay proof, int expanded, int checked,
                  int maxDepth, int duplicateStates, String phase, Long firstDeadEndVehicle,
                  List<Car> deepest, Map<Integer, Integer> acceptedByDepth, Map<String, Integer> rejected) { }

    private final Fixture fixture;
    private final Grid grid;
    private final List<StowageEngine.Vehicle> vehicles;
    private final Map<Long, List<Car>> staticCandidates;
    private final long deadline;
    private final int expansionLimit;
    private final Set<String> seen = new HashSet<>();
    private final Map<Integer, Integer> acceptedByDepth = new TreeMap<>();
    private final Map<String, Integer> rejected = new TreeMap<>();
    private int expanded;
    private int checked;
    private int maxDepth;
    private List<Car> deepest = List.of();
    private int duplicateStates;
    private String phase = "EXHAUSTED";
    private Long firstDeadEndVehicle;
    private Schedule result;
    private FreeSpaceVoyage.Replay proof;

    private Mixed30PackingDiagnostics(Fixture fixture, Grid grid, List<StowageEngine.Vehicle> vehicles,
                                      long timeLimitMillis, int expansionLimit) {
        this.fixture = fixture;
        this.grid = grid;
        this.vehicles = List.copyOf(vehicles);
        this.deadline = System.nanoTime() + timeLimitMillis * 1_000_000L;
        this.expansionLimit = expansionLimit;
        var options = new HashMap<Long, List<Car>>();
        for (var vehicle : vehicles) options.put(vehicle.id(), LegPlanner.choices(grid, vehicle, List.of(), null, 28100));
        this.staticCandidates = Map.copyOf(options);
    }

    static Result search(Fixture fixture, Grid grid, List<StowageEngine.Vehicle> vehicles,
                         long timeLimitMillis, int expansionLimit) {
        var search = new Mixed30PackingDiagnostics(fixture, grid, vehicles, timeLimitMillis, expansionLimit);
        var boardOrders = vehicles.stream().map(StowageEngine.Vehicle::board).distinct().sorted().toList();
        search.fillBoard(boardOrders, 0, new ArrayList<>());
        return new Result(search.result, search.proof, search.expanded, search.checked, search.maxDepth,
                search.duplicateStates, search.phase, search.firstDeadEndVehicle, List.copyOf(search.deepest),
                Map.copyOf(search.acceptedByDepth), Map.copyOf(search.rejected));
    }

    /** Continuous-coordinate MaxRects probe for the current 30 only; diagnostic, never a service verdict. */
    static MaxRectsResult maxRectsCurrentOnly(List<StowageEngine.Vehicle> vehicles,
                                               boolean casing, boolean height, boolean clearance, int orderMode) {
        var current = vehicles.stream().filter(v -> v.board() == 0).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        Comparator<StowageEngine.Vehicle> comparator = switch (orderMode) {
            case 0 -> Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed();
            case 1 -> Comparator.comparingInt(StowageEngine.Vehicle::width).reversed()
                    .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::length).reversed());
            case 2 -> Comparator.comparingInt(StowageEngine.Vehicle::exit)
                    .thenComparing(Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
            default -> Comparator.comparingInt(StowageEngine.Vehicle::height).reversed()
                    .thenComparing(Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
        };
        current.sort(comparator.thenComparingLong(StowageEngine.Vehicle::id));
        var free = new ArrayList<Rect>();
        double pad = clearance ? 300 : 0;
        double xMin = -5800 - pad, zMin = 6600 - pad;
        free.add(new Rect(xMin, zMin, 11600 + 2 * pad, 43000 + 2 * pad));
        if (casing) subtract(free, new Rect(-1400 - pad, 41900 - pad, 2800 + 2 * pad, 8300 + 2 * pad));
        var placements = new ArrayList<String>();
        for (var vehicle : current) {
            int pw = vehicle.width() + (clearance ? 600 : 0);
            int pl = vehicle.length() + (clearance ? 600 : 0);
            Rect selected = null;
            double bestShort = Double.POSITIVE_INFINITY, bestLong = Double.POSITIVE_INFINITY;
            for (var area : free) {
                if (pw > area.w || pl > area.h) continue;
                if (height && vehicle.height() > HeightZoneProfile.JOB.coveredMaxHeightMm
                        && area.y + pl > HeightZoneProfile.JOB.heightBoundaryMm + pad) continue;
                double dw = area.w - pw, dl = area.h - pl;
                double shortSide = Math.min(dw, dl), longSide = Math.max(dw, dl);
                if (shortSide < bestShort || shortSide == bestShort && longSide < bestLong) {
                    selected = area; bestShort = shortSide; bestLong = longSide;
                }
            }
            if (selected == null) return new MaxRectsResult(placements.size(), vehicle.id(), List.copyOf(placements), shapes(free));
            Rect used = new Rect(selected.x, selected.y, pw, pl);
            double x = used.x + pad + vehicle.width() / 2d;
            double z = used.y + pad + vehicle.length() / 2d;
            placements.add(vehicle.id() + "@" + x + "/" + z + "/" + vehicle.type() + "/" + vehicle.length() + "x" + vehicle.width());
            subtract(free, used);
        }
        return new MaxRectsResult(placements.size(), null, List.copyOf(placements), shapes(free));
    }

    private static List<String> shapes(List<Rect> free) {
        return free.stream().sorted(Comparator.comparingDouble((Rect r) -> r.w * r.h).reversed())
                .map(r -> String.format(java.util.Locale.ROOT, "%.0fx%.0f@%.0f,%.0f", r.w, r.h, r.x, r.y)).toList();
    }

    private record Rect(double x, double y, double w, double h) {
        boolean overlaps(Rect other) {
            return x < other.x + other.w && x + w > other.x && y < other.y + other.h && y + h > other.y;
        }
    }

    private static void subtract(List<Rect> free, Rect used) {
        var next = new ArrayList<Rect>();
        for (var area : free) {
            if (!area.overlaps(used)) { next.add(area); continue; }
            if (used.x > area.x) next.add(new Rect(area.x, area.y, used.x - area.x, area.h));
            if (used.x + used.w < area.x + area.w)
                next.add(new Rect(used.x + used.w, area.y, area.x + area.w - used.x - used.w, area.h));
            if (used.y > area.y) next.add(new Rect(area.x, area.y, area.w, used.y - area.y));
            if (used.y + used.h < area.y + area.h)
                next.add(new Rect(area.x, used.y + used.h, area.w, area.y + area.h - used.y - used.h));
        }
        next.removeIf(a -> a.w <= 0 || a.h <= 0);
        for (int i = 0; i < next.size(); i++) for (int j = next.size() - 1; j > i; j--) {
            if (contains(next.get(i), next.get(j))) next.remove(j);
            else if (contains(next.get(j), next.get(i))) { next.remove(i); i--; break; }
        }
        free.clear();
        free.addAll(next);
    }

    private static boolean contains(Rect outer, Rect inner) {
        return inner.x >= outer.x && inner.y >= outer.y && inner.x + inner.w <= outer.x + outer.w
                && inner.y + inner.h <= outer.y + outer.h;
    }

    private boolean fillBoard(List<Integer> boardOrders, int boardIndex, List<Car> placed) {
        observeDepth(placed);
        if (expired()) return false;
        if (boardIndex >= boardOrders.size()) return validateComplete(placed);
        int board = boardOrders.get(boardIndex);
        var pending = new ArrayList<>(vehicles.stream().filter(v -> v.board() == board).toList());
        return fillGroup(boardOrders, boardIndex, pending, placed);
    }

    private boolean fillGroup(List<Integer> boardOrders, int boardIndex,
                              List<StowageEngine.Vehicle> pending, List<Car> placed) {
        observeDepth(placed);
        if (expired()) return false;
        if (pending.isEmpty()) return fillBoard(boardOrders, boardIndex + 1, placed);

        StowageEngine.Vehicle selected = null;
        List<Car> selectedCandidates = List.of();
        int fewest = Integer.MAX_VALUE;
        for (var vehicle : pending) {
            var candidates = candidatesFor(vehicle, placed);
            if (candidates.size() < fewest || candidates.size() == fewest && larger(vehicle, selected)) {
                selected = vehicle;
                selectedCandidates = candidates;
                fewest = candidates.size();
            }
            if (fewest == 0) break;
        }
        if (selected == null || selectedCandidates.isEmpty()) {
            if (selected != null && firstDeadEndVehicle == null) firstDeadEndVehicle = selected.id();
            rejected.merge("NO_VALID_EXTREME_POINT", 1, Integer::sum);
            return false;
        }

        var ordered = new ArrayList<>(selectedCandidates);
        ordered.sort(Comparator.comparingDouble((Car car) -> edgeFit(car, placed))
                .thenComparingDouble(Car::z).thenComparingDouble(Car::x));
        var next = new ArrayList<>(pending);
        next.remove(selected);
        for (var pose : ordered) {
            if (expired()) return false;
            expanded++;
            placed.add(pose);
            observeDepth(placed);
            String signature = signature(placed);
            if (!seen.add(signature)) {
                duplicateStates++;
                placed.removeLast();
                continue;
            }
            acceptedByDepth.merge(placed.size(), 1, Integer::sum);
            if (fillGroup(boardOrders, boardIndex, next, placed)) return true;
            placed.removeLast();
        }
        return false;
    }

    private List<Car> candidatesFor(StowageEngine.Vehicle vehicle, List<Car> placed) {
        var generated = new LinkedHashSet<Car>(staticCandidates.getOrDefault(vehicle.id(), List.of()));
        generated.addAll(LegPlanner.choices(grid, vehicle, placed, null, 28100));
        var accepted = new ArrayList<Car>();
        for (var pose : generated) {
            try {
                for (int board = vehicle.board(); board < vehicle.exit(); board++) ZoneReplay.parked(pose, grid);
            } catch (IllegalArgumentException invalid) {
                rejected.merge("BOUNDARY_HEIGHT_OR_OBSTACLE", 1, Integer::sum);
                continue;
            }
            if (placed.stream().anyMatch(other -> overlapsVoyage(vehicle, other.v()) && ZoneReplay.gap(pose, other) < 600)) {
                rejected.merge("VEHICLE_CLEARANCE_600", 1, Integer::sum);
                continue;
            }
            var combined = new ArrayList<>(placed);
            combined.add(pose);
            if (!allowed(combined)) {
                rejected.merge("GROUP_OR_WEIGHT", 1, Integer::sum);
                continue;
            }
            accepted.add(pose);
        }
        return accepted;
    }

    private boolean validateComplete(List<Car> placed) {
        checked++;
        var schedule = ZonePlan.assemble(fixture, grid, placed);
        var replay = FreeSpaceVoyage.replay(fixture, schedule, FreeSpaceAccess.Gate.defaultGate(), true, 500, 1500, 30000);
        if (!"VALID_PLAN".equals(replay.status())) {
            rejected.merge("INDEPENDENT_REPLAY_" + replay.status(), 1, Integer::sum);
            return false;
        }
        FreeSpaceVoyage.verifyReplay(fixture, schedule, replay);
        result = schedule;
        proof = replay;
        phase = "VALIDATED";
        return true;
    }

    private boolean expired() {
        if (System.nanoTime() >= deadline) {
            phase = "TIME_LIMIT";
            return true;
        }
        if (expanded >= expansionLimit) {
            phase = "CANDIDATE_LIMIT";
            return true;
        }
        return false;
    }

    private void observeDepth(List<Car> cars) {
        if (cars.size() > maxDepth) {
            maxDepth = cars.size();
            deepest = List.copyOf(cars);
        }
    }

    private static boolean allowed(List<Car> cars) {
        var stops = new TreeSet<Integer>();
        for (var car : cars) {
            stops.add(car.v().board());
            stops.add(car.v().exit());
        }
        for (var visit : stops) {
            var active = cars.stream().filter(c -> c.v().board() <= visit && visit < c.v().exit()).map(Car::v).toList();
            if (!LoadingGroupPolicy.DEFAULT.allows(active) || active.stream().mapToDouble(StowageEngine.Vehicle::kg).sum() > 175277)
                return false;
        }
        return true;
    }

    private static boolean overlapsVoyage(StowageEngine.Vehicle a, StowageEngine.Vehicle b) {
        return a.board() < b.exit() && b.board() < a.exit();
    }

    private static boolean larger(StowageEngine.Vehicle a, StowageEngine.Vehicle b) {
        return b == null || (long) a.length() * a.width() > (long) b.length() * b.width();
    }

    /** Best-fit extreme points favor filling a lane end without changing the physical clearance rule. */
    private static double edgeFit(Car candidate, List<Car> placed) {
        double distance = Double.POSITIVE_INFINITY;
        for (var existing : placed) if (Math.abs(candidate.x() - existing.x()) < 1e-6) {
            distance = Math.min(distance, Math.min(Math.abs(candidate.lo() - existing.hi() - 600),
                    Math.abs(existing.lo() - candidate.hi() - 600)));
        }
        return Double.isFinite(distance) ? distance : Math.abs(candidate.z() - 28100) * .001;
    }

    private static String signature(List<Car> cars) {
        return cars.stream().map(c -> c.v().id() + "@" + c.x() + "/" + c.z()).sorted()
                .reduce("", (a, b) -> a + ";" + b);
    }
}
