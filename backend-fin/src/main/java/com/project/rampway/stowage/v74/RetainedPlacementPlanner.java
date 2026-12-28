package com.project.rampway.stowage.v74;

import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;

/** Current departure only. Confirmed on-board poses are immutable obstacles. */
final class RetainedPlacementPlanner {
    record BacktrackVehicleDiagnostic(int depth,long vehicleId,int candidateExpansions,
                                      int capacityRejected,int entryPathRejected,int deadEndBranches,
                                      int successfulBranches) { }
    private static final class MutableBacktrackDiagnostic {
        final int depth; final long vehicleId;
        int candidateExpansions,capacityRejected,entryPathRejected,deadEndBranches,successfulBranches;
        MutableBacktrackDiagnostic(int depth,long vehicleId){this.depth=depth;this.vehicleId=vehicleId;}
        BacktrackVehicleDiagnostic snapshot(){return new BacktrackVehicleDiagnostic(depth,vehicleId,candidateExpansions,
                capacityRejected,entryPathRejected,deadEndBranches,successfulBranches);}
    }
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
    private int backtrackExpanded;
    private boolean backtrackLimitReached;
    private final Map<Integer,MutableBacktrackDiagnostic> backtrackDiagnostics=new TreeMap<>();
    private List<Long> plannedSearchOrder=List.of();

    String failureReason() { return failureReason; }
    List<BacktrackVehicleDiagnostic> backtrackDiagnostics() {
        return backtrackDiagnostics.values().stream().map(MutableBacktrackDiagnostic::snapshot).toList();
    }
    List<Long> plannedSearchOrder() { return plannedSearchOrder; }
    String searchSummary() {
        return "expanded="+backtrackExpanded+", limitReached="+backtrackLimitReached
                +", vehicleOrder="+plannedSearchOrder+", byDepth="+backtrackDiagnostics();
    }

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
        return path(c, live, entering, sequence, null);
    }

    private boolean path(Car c, Collection<Car> live, boolean entering, int sequence,
                         List<FreeSpaceAccess.Proof> trace) {
        var search = FreeSpaceAccess.plan(stop, sequence, entering, c, gate, live, 5000, 30000);
        var proof = search.proof();
        if (proof == null) {
            lastPathFailure = search.status();
            return false;
        }
        FreeSpaceVerifier.verify(proof, stop, sequence, entering, c, gate, live);
        if (trace != null) trace.add(proof);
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
        if(CentralSpaceCandidates.laterThanAnother(v,live)) {
            xs.add(0d);
            zs.addAll(CentralSpaceCandidates.centers(v,live));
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
    /** Counts open anchor positions for a vehicle, used only as a fail-first ordering heuristic. */
    private int spaceOptions(Vehicle v,List<Car> live) {
        double xmin=-5800+v.width()/2d,xmax=5800-v.width()/2d;
        double zmin=6600+v.length()/2d,zmax=49600-v.length()/2d;
        if(xmin>xmax||zmin>zmax)return 0;
        var xs=new TreeSet<Double>();var zs=new TreeSet<Double>();
        xs.add(xmin);xs.add(xmax);xs.add(0d);
        zs.add(zmin);zs.add(zmax);zs.add(28100d);zs.add(HeightZoneProfile.JOB.heightBoundaryMm-v.length()/2d);
        for(var c:live) {
            double dx=(v.width()+c.v().width())/2d+600,dz=(v.length()+c.v().length())/2d+600;
            xs.add(c.x()-dx);xs.add(c.x()+dx);zs.add(c.z()-dz);zs.add(c.z()+dz);
        }
        int count=0;
        for(double x:xs)for(double z:zs)if(geometry(car(v,x,z),live))count++;
        return count;
    }
    /** Prefer an earlier placement that leaves more actual anchors for the next constrained arrival. */
    private List<Car> prioritizeSpace(List<Car> options,List<Vehicle> arrivals,int index,List<Car> live) {
        if(index+1>=arrivals.size())return options;
        var next=arrivals.get(index+1);
        record Scored(Car car,int futureOptions,double centerScore) { }
        var scored=new ArrayList<Scored>();
        for(var pose:options) {
            var nextLive=new ArrayList<>(live);nextLive.add(pose);
            scored.add(new Scored(pose,spaceOptions(next,nextLive),score(nextLive)));
        }
        scored.sort(Comparator.comparingInt(Scored::futureOptions).reversed()
                .thenComparingDouble(Scored::centerScore));
        return scored.stream().map(Scored::car).toList();
    }
    /** Keep center-ranked, edge, and spread-out poses so lookahead can select space-producing branches. */
    private static List<Car> diverseShortlist(List<Car> options,int limit) {
        if(options.size()<=limit)return options;
        var selected=new LinkedHashSet<Car>();
        int edge=Math.min(3,limit/4);
        for(int i=0;i<edge;i++)selected.add(options.get(i));
        for(int i=0;i<edge;i++)selected.add(options.get(options.size()-1-i));
        for(int slot=1;selected.size()<limit&&slot<=limit;slot++) {
            int index=(int)Math.round((double)slot*(options.size()-1)/(limit+1));
            selected.add(options.get(index));
        }
        for(var option:options)if(selected.size()<limit)selected.add(option);
        return List.copyOf(selected);
    }
    private boolean unloadable(List<Car> cars) { return unloadable(cars, null); }

    private boolean unloadable(List<Car> cars, List<FreeSpaceAccess.Proof> trace) {
        var live = new ArrayList<>(cars);
        var stops=new TreeSet<Integer>();
        for(var c:cars)stops.add(overdue.contains(c.v().id())?stop:c.v().exit());
        for(int visit:stops) {
            var off=live.stream().filter(c->(overdue.contains(c.v().id())?stop:c.v().exit())==visit).toList();
            if(!unloadAt(visit,live,off,trace))return false;
        }
        return true;
    }
    private boolean unloadAt(int visit,List<Car> live,List<Car> due,List<FreeSpaceAccess.Proof> trace) {
        var occupied=new TreeMap<Long,Car>();live.forEach(c->occupied.put(c.v().id(),c));
        var events=new ArrayList<FreeSpaceAccess.Proof>();
        boolean ok=FreeSpaceVoyage.order(visit,false,due,occupied,events,gate,
                new FreeSpaceVoyage.Budget(500,5000,30000),true);
        if(!ok) {
            var failure=FreeSpaceVoyage.lastFailure();
            lastUnloadVehicleId=failure==null?null:failure.id();
            lastUnloadPathStatus=failure==null?"ORDER_SEARCH_EXHAUSTED":failure.reason();
            return false;
        }
        live.removeIf(c->!occupied.containsKey(c.v().id()));
        if(trace!=null)trace.addAll(events);
        return true;
    }
    private boolean dischargeCurrent(List<Car> live) {
        var due=live.stream().filter(c->overdue.contains(c.v().id())).toList();
        return unloadAt(stop,live,due,null);
    }
    private List<Car> includeDischargedFixed(List<Car> live) {
        var result=new ArrayList<Car>();
        fixed.values().stream().filter(c->overdue.contains(c.v().id())).forEach(result::add);
        result.addAll(live);return List.copyOf(result);
    }
    /** Diagnostic replay only. Confirmed coordinates are never changed. */
    List<FreeSpaceVoyage.PassageStep> passageSteps(List<Car> solution) {
        return FreeSpaceVoyage.describePassage(new ArrayList<>(fixed.values()), passageProofs(solution), gate);
    }

    // 저장된 좌표와 순서를 그대로 재생해 검증된 경로를 반환한다.
    List<FreeSpaceAccess.Proof> savedPathProofs(JsonNode rows) {
        var byId = new HashMap<Long, Vehicle>();
        manifest.forEach(v -> byId.put(v.id(), v));
        var ordered = new TreeMap<Integer, Car>();
        for (var row : rows) {
            long id = row.path("reservationVehicleId").asLong();
            if (!fixed.containsKey(id)) {
                ordered.put(row.path("loadingOrder").asInt(), car(byId.get(id),
                        row.path("xMm").asDouble() - 6400, row.path("yMm").asDouble()));
            }
        }
        return passageProofs(new ArrayList<>(ordered.values()));
    }

    private List<FreeSpaceAccess.Proof> passageProofs(List<Car> solution) {
        var initial=new ArrayList<>(fixed.values());
        var live=new TreeMap<Long,Car>();initial.forEach(c->live.put(c.v().id(),c));
        var events=new ArrayList<FreeSpaceAccess.Proof>();
        var budget=new FreeSpaceVoyage.Budget(500,5000,30000);
        var currentDue=initial.stream().filter(c->overdue.contains(c.v().id())).toList();
        check(FreeSpaceVoyage.order(stop,false,currentDue,live,events,gate,budget,true),"CURRENT_UNLOAD_UNVERIFIED");
        for(var c:solution)if(!fixed.containsKey(c.v().id())) {
            var proof=FreeSpaceAccess.plan(stop,events.size(),true,c,gate,live.values(),5000,30000).proof();
            check(proof!=null,"ENTRY_UNVERIFIED");
            FreeSpaceVerifier.verify(proof,stop,events.size(),true,c,gate,live.values());
            events.add(proof);live.put(c.v().id(),c);
        }
        var exits=new TreeSet<Integer>();live.values().forEach(c->exits.add(c.v().exit()));
        for(int exit:exits) {
            var due=live.values().stream().filter(c->c.v().exit()==exit).toList();
            check(FreeSpaceVoyage.order(exit,false,due,live,events,gate,budget,true),"FUTURE_UNLOAD_UNVERIFIED");
        }
        return events;
    }
    /** Bounded reallocation of newly-arriving vehicles only; confirmed poses are the immutable root. */
    private List<Car> backtrack(List<Vehicle> arrivals, int index, List<Car> live, long deadline) {
        if (System.nanoTime() >= deadline || backtrackExpanded >= 20_000) {
            backtrackLimitReached = true;
            return null;
        }
        if (index == arrivals.size()) return unloadable(live) ? List.copyOf(live) : null;
        var vehicle = arrivals.get(index);
        var stats=backtrackDiagnostics.computeIfAbsent(index,ignored->new MutableBacktrackDiagnostic(index,vehicle.id()));
        var allOptions = candidates(vehicle, live);
        // The score-ordered shortlist is itself a search bound. Do not describe exhaustion of
        // this subset as proof that the physical deck has no solution.
        if (allOptions.size() > 12) backtrackLimitReached = true;
        var options = prioritizeSpace(diverseShortlist(allOptions,12),arrivals,index,live);
        for (var pose : options) {
            if (System.nanoTime() >= deadline || backtrackExpanded >= 20_000) {
                backtrackLimitReached = true;
                return null;
            }
            backtrackExpanded++;
            stats.candidateExpansions++;
            var next = new ArrayList<>(live); next.add(pose);
            if (!capacity(next)) {stats.capacityRejected++;continue;}
            if (!path(pose, live, true, next.size()-1)) {stats.entryPathRejected++;continue;}
            var solution = backtrack(arrivals, index+1, next, deadline);
            if (solution != null) {stats.successfulBranches++;return solution;}
            stats.deadEndBranches++;
        }
        return null;
    }
    private List<Car> recover(List<Vehicle> arrivals, List<Car> fixedRoot) {
        backtrackExpanded = 0;
        backtrackLimitReached = false;
        backtrackDiagnostics.clear();
        return backtrack(arrivals, 0, List.copyOf(fixedRoot), System.nanoTime()+1_000_000_000L);
    }
    List<Car> solve() { return solveInternal(null,false); }
    List<Car> solveWithOriginalOrderForComparison() { return solveInternal(null,true); }
    List<Car> solveWithVehicleFirst(long vehicleId) { return solveInternal(vehicleId,false); }

    // 신규 차량이 적을 때는 첫 번째 완전 검증 해를 먼저 시도한다.
    // 실패하면 기존 다중 후보 탐색으로 돌아가며 경로·하중 검증은 그대로 적용한다.
    private List<Car> firstFeasible(List<Vehicle> arrivals, List<Car> initial) {
        if (arrivals.size() > 4) return null;
        var live = new ArrayList<>(initial);
        for (var vehicle : arrivals) {
            Car selected = null;
            for (var candidate : candidates(vehicle, live)) {
                var next = new ArrayList<>(live);
                next.add(candidate);
                if (capacity(next) && path(candidate, live, true, next.size() - 1)) {
                    selected = candidate;
                    break;
                }
            }
            if (selected == null) return null;
            live.add(selected);
        }
        return unloadable(live) ? live : null;
    }

    private List<Car> solveInternal(Long firstVehicleId,boolean originalOrder) {
        failureReason = "현재 탐색에서 해를 찾지 못했습니다.";
        lastUnloadVehicleId = null;
        lastUnloadPathStatus = null;
        var initial = new ArrayList<>(fixed.values());
        check(initial.stream().allMatch(c -> geometry(c, initial)) && capacity(initial), "INVALID_FIXED_STATE");
        if(!dischargeCurrent(initial)) {
            failureReason="현재 기항지 하선 경로 미검증 차량 "+lastUnloadVehicleId+" "+lastUnloadPathStatus;
            return null;
        }
        var arrivals = manifest.stream().filter(v -> !fixed.containsKey(v.id()))
                .sorted(Comparator.comparingInt(Vehicle::exit).reversed()
                        .thenComparing(Comparator.comparingDouble(Vehicle::kg).reversed())
                        .thenComparingLong(Vehicle::id)).collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        // Fail-first ordering puts vehicles with the fewest geometric anchors first; tie-breaks
        // preserve the existing longest-dwell/heaviest ordering. Fixed loaded vehicles are absent.
        if(!originalOrder)arrivals.sort(Comparator
                .comparingInt((Vehicle v)->firstVehicleId!=null&&v.id()==firstVehicleId?0:1)
                .thenComparingInt(v->spaceOptions(v,initial))
                .thenComparing(Comparator.comparingInt(Vehicle::exit).reversed())
                .thenComparing(Comparator.comparingDouble(Vehicle::kg).reversed())
                .thenComparingLong(Vehicle::id));
        plannedSearchOrder=arrivals.stream().map(Vehicle::id).toList();
        if (!originalOrder) {
            var quick = firstFeasible(arrivals, initial);
            if (quick != null) return includeDischargedFixed(quick);
        }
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
            if (beam.isEmpty()) {
                var recovered = recover(arrivals, initial);
                if (recovered != null) return includeDischargedFixed(recovered);
                failureReason = "국소 재배치 탐색 " + (backtrackLimitReached ? "한도 도달" : "후보 공간 소진")
                        + " (확장 " + backtrackExpanded + ", 마지막 차량 " + v.id()
                        + ", 순서 " + arrivals.stream().map(Vehicle::id).toList()
                        + ", 깊이별 " + backtrackDiagnostics() + ")";
                return null;
            }
        }
        for (var live : beam) if (unloadable(live)) return includeDischargedFixed(live);
        var recovered = recover(arrivals, initial);
        if (recovered != null) return includeDischargedFixed(recovered);
        failureReason = "생성된 후보 모두 하선 경로 검증을 통과하지 못했습니다. 마지막 실패 차량 ID "
                + lastUnloadVehicleId + ", 경로 판정 " + lastUnloadPathStatus
                + ", 고정 차량 ID " + fixed.keySet() + ", 재배치 탐색 "
                + (backtrackLimitReached ? "한도 도달" : "후보 공간 소진")
                + " (확장 " + backtrackExpanded + ", 순서 " + plannedSearchOrder
                + ", 깊이별 " + backtrackDiagnostics() + ")입니다.";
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
    String validate(JsonNode rows) { return validate(rows, null); }

    String validate(JsonNode rows, List<FreeSpaceAccess.Proof> trace) {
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
            var due = live.stream().filter(c -> overdue.contains(c.v().id())).toList();
            if (!unloadAt(stop, live, due, trace)) return "UNLOADING_PATH_UNVERIFIED";
            int sequence = trace == null ? 0 : trace.size();
            for (var c : ordered.values()) {
                if (!geometry(c, live) || !path(c, live, true, sequence++, trace)) return "BOARDING_PATH_OR_GEOMETRY";
                live.add(c);
            }
            if (!capacity(live)) return "WEIGHT_OR_GROUP";
            return unloadable(live, trace) ? null : "UNLOADING_PATH_UNVERIFIED";
        } catch (IllegalArgumentException | IllegalStateException ex) { return "RETAINED_VALIDATION_FAILED"; }
    }
}
