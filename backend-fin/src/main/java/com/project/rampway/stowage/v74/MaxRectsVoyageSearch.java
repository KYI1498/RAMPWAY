package com.project.rampway.stowage.v74;

import java.util.*;

import static com.project.rampway.stowage.v74.ReservationWitness.Fixture;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/**
 * Continuous-coordinate extreme-point packing for DYNAMIC lane policy. It proposes layouts only;
 * each complete proposal must pass the unchanged independent voyage/path replay before use.
 */
final class MaxRectsVoyageSearch {
    record Result(Schedule schedule, FreeSpaceVoyage.Replay proof, int variants, int expanded, int checked, int placed,
                  Long blockedVehicle, String failure, String replayFailureDetail,
                  List<VariantFailure> variantFailures) { }
    record VariantFailure(int initialMode, int laterMode, String status, int stop, Long vehicleId,
                          Boolean entering, String reason, int sequence, int attempt, Set<Long> liveIds,
                          int eventAttempts, int pathEdges,
                          Schedule schedule, FreeSpaceVoyage.Replay replay) { }
    private record Rect(double x, double z, double width, double length) {
        boolean overlaps(Rect other) {
            return x < other.x + other.width && x + width > other.x
                    && z < other.z + other.length && z + length > other.z;
        }
        double area() { return width * length; }
    }
    private record Pose(Car car, Rect envelope, double score) { }
    private record Repair(Schedule schedule, FreeSpaceVoyage.Replay proof, int expanded, int checked) { }

    private MaxRectsVoyageSearch() { }

    static Result search(Fixture fixture, Grid grid, List<StowageEngine.Vehicle> source) {
        if (source.stream().anyMatch(v -> v.board() < 0 || v.exit() > fixture.visits().size()))
            return new Result(null, null, 0, 0, 0, 0, null, "INVALID_ROUTE_ORDER", null, List.of());
        if (!routeLimitsAllow(fixture, source)) return new Result(null, null, 0, 0, 0, 0, null,
                "SAFETY_GROUP_OR_WEIGHT_REJECTED", null, List.of());
        Long blocked = null;
        String failure = "NO_STATIC_LAYOUT";
        int variants = 0;
        int expanded = 0, checked = 0;
        String replayFailureDetail = null;
        var failures = new ArrayList<VariantFailure>();
        // Keep the current-stop layout search independent from future boarding layouts. The first
        // group can use an exit-aware start while later groups explore separate residual-space
        // policies; every complete schedule still passes the unchanged full-voyage replay.
        for (int initialMode = 4; initialMode < 8; initialMode++) {
            // The first 32 variants preserve the prior MaxRects/EP ordering. The next
            // 32 use the same candidate family with a future-discharge accessibility
            // preference for later boarding groups.
            for (int laterMode = 0; laterMode < 16; laterMode++) {
                variants++;
                var result = packVariant(fixture, grid, source, initialMode, laterMode);
                expanded += result.expanded();
                if (result.failure() != null) {
                    blocked = result.blockedVehicle();
                    if (replayFailureDetail == null) failure = result.failure();
                    failures.add(new VariantFailure(initialMode, laterMode, result.failure(), -1,
                            result.blockedVehicle(), null, result.failure(), -1, 0, Set.of(), 0, 0, null, null));
                    continue;
                }
                checked++;
                var replay = FreeSpaceVoyage.replay(fixture, result.schedule(), FreeSpaceAccess.Gate.defaultGate(),
                        true, 500, 1500, 30000);
                if (!"VALID_PLAN".equals(replay.status())) {
                    failure = "UNLOAD_PATH_REPLAY_FAILED:" + replay.status();
                    var pathFailure = FreeSpaceVoyage.lastFailure();
                    replayFailureDetail = pathFailure == null ? replay.status() : "stop=" + pathFailure.stop()
                            + ",vehicle=" + pathFailure.id() + ",entering=" + pathFailure.entering()
                            + ",reason=" + pathFailure.reason() + ",live=" + pathFailure.liveIds();
                    failures.add(new VariantFailure(initialMode, laterMode, replay.status(),
                            pathFailure == null ? -1 : pathFailure.stop(), pathFailure == null ? null : pathFailure.id(),
                            pathFailure == null ? null : pathFailure.entering(),
                            pathFailure == null ? replay.status() : pathFailure.reason(),
                            pathFailure == null ? replay.events().size() : pathFailure.sequence(),
                            pathFailure == null ? replay.eventAttempts() : pathFailure.attempt(),
                            pathFailure == null ? Set.of() : pathFailure.liveIds(), replay.eventAttempts(),
                            replay.pathEdges(), result.schedule(), replay));
                    continue;
                }
                FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), replay);
                return new Result(result.schedule(), replay, variants, expanded, checked, source.size(), null,
                        "VALIDATED", null, List.copyOf(failures));
            }
        }
        var repair = repairFutureAccess(fixture, grid, failures);
        expanded += repair.expanded();
        checked += repair.checked();
        if (repair.schedule() != null) {
            FreeSpaceVoyage.verifyReplay(fixture, repair.schedule(), repair.proof());
            return new Result(repair.schedule(), repair.proof(), variants, expanded, checked, source.size(), null,
                    "VALIDATED_FUTURE_ACCESS_FEEDBACK", null, List.copyOf(failures));
        }
        if (repair.expanded() > 0) failure += ":FUTURE_ACCESS_FEEDBACK_EXHAUSTED";
        return new Result(null, null, variants, expanded, checked,
                blocked == null ? 0 : Math.max(0, source.size() - 1), blocked, failure, replayFailureDetail,
                List.copyOf(failures));
    }

    /**
     * Reposition only uncommitted vehicles on a planning copy after independent replay
     * identifies an unload-path failure. Future boarders are prioritized, then the
     * direct blocker set; every trial is rebuilt and replayed from the beginning.
     */
    private static Repair repairFutureAccess(Fixture fixture, Grid grid, List<VariantFailure> failures) {
        int expanded = 0, checked = 0;
        var visited = new HashSet<Schedule>();
        for (var failure : failures) {
            if (failure.schedule() == null || failure.replay() == null || failure.vehicleId() == null
                    || !Boolean.FALSE.equals(failure.entering())) continue;
            if (!visited.add(failure.schedule())) continue;
            var bookings = new ArrayList<>(bookings(failure.schedule()));
            var target = bookings.stream().filter(c -> c.v().id() == failure.vehicleId()).findFirst().orElse(null);
            if (target == null) continue;

            var relevant = new LinkedHashSet<Long>();
            // Later boarders that stay aboard beyond the failed vehicle can block its
            // future route even though their rectangles do not collide at rest.
            bookings.stream().filter(c -> failure.liveIds().contains(c.v().id())
                            && c.v().board() > target.v().board() && c.v().exit() > target.v().exit())
                    .sorted(Comparator.comparingInt((Car c) -> c.v().exit()).reversed()
                            .thenComparingLong(c -> c.v().id()))
                    .forEach(c -> relevant.add(c.v().id()));

            // Also include cars whose removal alone opens a route to the failed vehicle.
            for (var blocker : bookings) {
                if (blocker.v().id() == target.v().id() || !failure.liveIds().contains(blocker.v().id())) continue;
                var without = bookings.stream().filter(c -> c.v().id() != blocker.v().id()).toList();
                var path = FreeSpaceAccess.plan(failure.stop(), failure.sequence(), false, target,
                        FreeSpaceAccess.Gate.defaultGate(), without, 800, 12000);
                if (path.proof() != null) relevant.add(blocker.v().id());
            }
            if (relevant.isEmpty()) continue;

            var options = new LinkedHashMap<Long, List<Car>>();
            for (long id : relevant) {
                var old = bookings.stream().filter(c -> c.v().id() == id).findFirst().orElse(null);
                if (old == null) continue;
                var candidates = new ArrayList<>(LegPlanner.choices(grid, old.v(), bookings, old, target.z()));
                candidates.removeIf(c -> c.equals(old));
                candidates.sort(Comparator
                        .comparingInt((Car c) -> futureUnloadBlockRisk(c.x(), c.z(), c.v(),
                                bookings.stream().filter(existing -> existing != old).toList()))
                        .thenComparing(Comparator.comparingDouble((Car c) -> Math.abs(c.x() - target.x())).reversed())
                        .thenComparing(Comparator.comparingDouble(Car::z).reversed()));
                options.put(id, List.copyOf(candidates));
            }

            for (var entry : options.entrySet()) {
                for (var candidate : entry.getValue().stream().limit(32).toList()) {
                    expanded++;
                    var trial = replaceBooking(fixture, grid, failure.schedule(), entry.getKey(), candidate);
                    checked++;
                    var replay = FreeSpaceVoyage.replay(fixture, trial, FreeSpaceAccess.Gate.defaultGate(),
                            true, 500, 1500, 30000);
                    if ("VALID_PLAN".equals(replay.status())) return new Repair(trial, replay, expanded, checked);
                }
            }

            var ids = new ArrayList<>(options.keySet());
            outer: for (int a = 0; a < ids.size(); a++) for (int b = a + 1; b < ids.size(); b++) {
                var firstId = ids.get(a); var secondId = ids.get(b);
                var firstOptions = options.get(firstId).stream().limit(8).toList();
                var secondOptions = options.get(secondId).stream().limit(8).toList();
                for (var first : firstOptions) for (var second : secondOptions) {
                    if (ZoneReplay.gap(first, second) < 600) continue;
                    expanded++;
                    var trialBookings = new ArrayList<>(bookings);
                    trialBookings.replaceAll(c -> c.v().id() == firstId ? first
                            : c.v().id() == secondId ? second : c);
                    var trial = ZonePlan.assemble(fixture, grid, trialBookings);
                    checked++;
                    var replay = FreeSpaceVoyage.replay(fixture, trial, FreeSpaceAccess.Gate.defaultGate(),
                            true, 500, 1500, 30000);
                    if ("VALID_PLAN".equals(replay.status())) return new Repair(trial, replay, expanded, checked);
                    if (expanded >= 256) break outer;
                }
            }
            if (expanded >= 512) break;
        }
        return new Repair(null, null, expanded, checked);
    }

    private static Schedule replaceBooking(Fixture fixture, Grid grid, Schedule schedule, long id, Car replacement) {
        var bookings = new ArrayList<>(bookings(schedule));
        bookings.replaceAll(c -> c.v().id() == id ? replacement : c);
        return ZonePlan.assemble(fixture, grid, bookings);
    }

    private static Result packVariant(Fixture fixture, Grid grid, List<StowageEngine.Vehicle> source,
                                      int initialMode, int laterMode) {
        var cars = new ArrayList<Car>();
        var boardOrders = source.stream().map(StowageEngine.Vehicle::board).distinct().sorted().toList();
        int firstBoard = boardOrders.getFirst();
        for (int board : boardOrders) {
            int orderMode = board == firstBoard ? initialMode : laterMode;
            var free = new ArrayList<Rect>();
            free.add(new Rect(-6100, 6300, 12200, 43600));
            subtract(free, new Rect(-1700, 41600, 3400, 8900));
            for (var old : cars) if (old.v().board() < board && old.v().exit() > board)
                subtract(free, envelope(old));

            var pending = new ArrayList<>(source.stream().filter(v -> v.board() == board).toList());
            pending.sort(order(orderMode));
            for (var vehicle : pending) {
                Pose chosen = choose(free, grid, vehicle, orderMode, cars);
                if (chosen == null) return new Result(null, null, initialMode * 100 + laterMode, cars.size() + 1, 0,
                        cars.size(), vehicle.id(), "NO_DYNAMIC_EXTREME_POINT", null, List.of());
                if (cars.stream().anyMatch(old -> overlapVoyage(vehicle, old.v()) && ZoneReplay.gap(chosen.car(), old) < 600))
                    return new Result(null, null, initialMode * 100 + laterMode, cars.size() + 1, 0,
                            cars.size(), vehicle.id(), "CLEARANCE_600_REJECTED", null, List.of());
                var candidate = new ArrayList<>(cars);
                candidate.add(chosen.car());
                if (!routeLimitsAllow(fixture, candidate.stream().map(Car::v).toList()))
                    return new Result(null, null, initialMode * 100 + laterMode, cars.size() + 1, 0,
                            cars.size(), vehicle.id(), "SAFETY_GROUP_OR_WEIGHT_REJECTED", null, List.of());
                cars.add(chosen.car());
                subtract(free, chosen.envelope());
            }
        }
        var schedule = ZonePlan.assemble(fixture, grid, cars);
        return new Result(schedule, null, initialMode * 100 + laterMode, cars.size(), 0, cars.size(), null,
                null, null, List.of());
    }

    private static Comparator<StowageEngine.Vehicle> order(int mode) {
        if (mode >= 4) {
            Comparator<StowageEngine.Vehicle> exitFirst = Comparator.comparingInt(StowageEngine.Vehicle::exit);
            return switch (mode) {
                case 4 -> exitFirst.thenComparing(Comparator.comparingLong(
                        (StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
                case 5 -> exitFirst.thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::width).reversed())
                        .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::length).reversed());
                case 6 -> exitFirst.thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::height).reversed())
                        .thenComparing(Comparator.comparingLong(
                                (StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
                default -> exitFirst.thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::length).reversed())
                        .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::width).reversed());
            };
        }
        return switch (mode) {
            case 0 -> Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed();
            case 1 -> Comparator.comparingInt(StowageEngine.Vehicle::width).reversed()
                    .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::length).reversed());
            case 2 -> Comparator.comparingInt(StowageEngine.Vehicle::exit)
                    .thenComparing(Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
            default -> Comparator.comparingInt(StowageEngine.Vehicle::height).reversed()
                    .thenComparing(Comparator.comparingLong((StowageEngine.Vehicle v) -> (long) v.length() * v.width()).reversed());
        };
    }

    private static Pose choose(List<Rect> free, Grid grid, StowageEngine.Vehicle vehicle, int orderMode,
                               List<Car> alreadyPlaced) {
        int width = vehicle.width() + 600, length = vehicle.length() + 600;
        Pose best = null;
        double bestPrimary = Double.POSITIVE_INFINITY, bestSecondary = Double.POSITIVE_INFINITY;
        double bestTertiary = Double.POSITIVE_INFINITY;
        for (var area : free) {
            if (width > area.width || length > area.length) continue;
            if (vehicle.height() > HeightZoneProfile.JOB.coveredMaxHeightMm
                    && area.z + length > HeightZoneProfile.JOB.heightBoundaryMm + 300) continue;
            double dw = area.width - width, dl = area.length - length;
            double shortSide = Math.min(dw, dl), longSide = Math.max(dw, dl);
            double x = area.x + 300 + vehicle.width() / 2d;
            double z = area.z + 300 + vehicle.length() / 2d;
            double primary, secondary, tertiary;
            int rankingMode = orderMode % 8;
            if (rankingMode >= 4) {
                // Put vehicles with earlier discharge first and use an accessible low-z
                // extreme point before optimizing fit. Variants alter only deterministic tie order.
                primary = z;
                secondary = switch (rankingMode) {
                    case 4 -> Math.abs(x);
                    case 5 -> shortSide;
                    case 6 -> Math.abs(x) * 0.01 + shortSide;
                    default -> Math.abs(x);
                };
                tertiary = switch (rankingMode) {
                    case 4 -> shortSide;
                    case 5 -> Math.abs(x);
                    case 6 -> longSide;
                    default -> longSide;
                };
            } else {
                primary = shortSide;
                secondary = longSide;
                tertiary = rankingMode % 2 == 1 ? Math.abs(x) : z;
            }
            if (orderMode >= 8) {
                // A later-boarder that outlives an already-placed vehicle must not
                // occupy the ramp-side part of that vehicle's lateral corridor.
                // The independent voyage replay remains authoritative; this only
                // changes candidate preference and never relaxes a safety check.
                primary += futureUnloadBlockRisk(x, z, vehicle, alreadyPlaced) * 1_000_000_000d;
            }
            if (primary > bestPrimary || primary == bestPrimary && secondary > bestSecondary
                    || primary == bestPrimary && secondary == bestSecondary && tertiary >= bestTertiary) continue;
            Car car;
            try {
                car = ZonePlan.dynamicCar(grid, vehicle, x, z);
                ZoneReplay.parked(car, grid);
            } catch (IllegalArgumentException invalid) { continue; }
            var envelope = new Rect(area.x, area.z, width, length);
            best = new Pose(car, envelope, primary * 1_000_000d + secondary * 1_000d + tertiary);
            bestPrimary = primary;
            bestSecondary = secondary;
            bestTertiary = tertiary;
        }
        return best;
    }

    static int futureUnloadBlockRisk(double x, double z, StowageEngine.Vehicle candidate,
                                     List<Car> alreadyPlaced) {
        int conflicts = 0;
        for (var older : alreadyPlaced) {
            if (candidate.board() >= older.v().exit() || older.v().board() >= candidate.exit()) continue;
            if (candidate.exit() <= older.v().exit()) continue;
            double lateralRequired = (candidate.width() + older.v().width()) / 2d + 600d;
            // z increases from the bow ramp toward the stern. A later-discharge
            // vehicle in front of an earlier-discharge vehicle can obstruct its
            // future route even when both rectangles are currently collision-free.
            if (Math.abs(x - older.x()) < lateralRequired && z < older.z()) conflicts++;
        }
        return conflicts;
    }

    private static Rect envelope(Car car) {
        return new Rect(car.left() - 300, car.lo() - 300, car.v().width() + 600, car.v().length() + 600);
    }

    private static void subtract(List<Rect> free, Rect used) {
        var next = new ArrayList<Rect>();
        for (var area : free) {
            if (!area.overlaps(used)) { next.add(area); continue; }
            if (used.x > area.x) next.add(new Rect(area.x, area.z, used.x - area.x, area.length));
            if (used.x + used.width < area.x + area.width)
                next.add(new Rect(used.x + used.width, area.z, area.x + area.width - used.x - used.width, area.length));
            if (used.z > area.z) next.add(new Rect(area.x, area.z, area.width, used.z - area.z));
            if (used.z + used.length < area.z + area.length)
                next.add(new Rect(area.x, used.z + used.length, area.width, area.z + area.length - used.z - used.length));
        }
        next.removeIf(r -> r.width <= 0 || r.length <= 0);
        for (int i = 0; i < next.size(); i++) for (int j = next.size() - 1; j > i; j--) {
            if (contains(next.get(i), next.get(j))) next.remove(j);
            else if (contains(next.get(j), next.get(i))) { next.remove(i); i--; break; }
        }
        free.clear();
        free.addAll(next);
    }

    private static boolean contains(Rect outer, Rect inner) {
        return inner.x >= outer.x && inner.z >= outer.z && inner.x + inner.width <= outer.x + outer.width
                && inner.z + inner.length <= outer.z + outer.length;
    }

    private static boolean overlapVoyage(StowageEngine.Vehicle a, StowageEngine.Vehicle b) {
        return a.board() < b.exit() && b.board() < a.exit();
    }

    private static boolean routeLimitsAllow(Fixture fixture, List<StowageEngine.Vehicle> vehicles) {
        for (var stop : fixture.visits()) {
            var active = vehicles.stream().filter(v -> v.board() <= stop.order() && stop.order() < v.exit()).toList();
            if (!LoadingGroupPolicy.DEFAULT.allows(active)
                    || active.stream().mapToDouble(StowageEngine.Vehicle::kg).sum() > 175277) return false;
        }
        return true;
    }
}
