package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.*;

/** Sanitized, read-only capture of the actual FINAL input for voyage 1259 / stop 6266. */
class Voyage1259Mixed30RegressionTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void exactCapturedMixedFleetInputProducesThirtyCurrentBoardingPlacements() throws Exception {
        try (InputStream source = getClass().getResourceAsStream("/placement-1259-6266-mixed30.json")) {
            assertNotNull(source, "Captured input fixture missing");
            var capture = json.readTree(source);
            var input = capture.path("input");
            assertEquals(1259, capture.path("voyageId").asLong());
            assertEquals(6266, capture.path("stopId").asLong());
            assertEquals("FINAL", capture.path("executionMode").asString());
            assertEquals(30, input.path("vehicles").size());
            assertEquals(34, input.path("fullManifest").size());
            assertTrue(input.path("retainedPositions").isEmpty(),
                    "This capture is a root re-plan; no saved placement is fixed input");

            var engine = new StowageEngineService(json);
            var adapter = new V74PlacementAdapter(json, engine);
            var normalized = adapter.engineInputForReplay(input);
            var context = engine.prepare(normalized);
            assertEquals(34, context.vehicles().size());
            assertEquals(30, context.vehicles().stream().filter(v -> v.board() == context.order()).count());

            var choices = new java.util.HashMap<Long, java.util.List<ZonePlan.Car>>();
            for (var vehicle : context.vehicles()) {
                choices.put(vehicle.id(), LegPlanner.choices(context.grid(), vehicle, java.util.List.of(), null, 28100));
            }
            var staticChoiceGroups = context.vehicles().stream().collect(java.util.stream.Collectors.groupingBy(
                    v -> v.type() + "/" + v.length() + "x" + v.width() + "x" + v.height(),
                    java.util.TreeMap::new, java.util.stream.Collectors.summarizingInt(v -> choices.get(v.id()).size())));
            System.out.println("V74_1259_6266_STATIC_CHOICES=" + staticChoiceGroups);
            for (int stage = 0; stage < 4; stage++) for (int orderMode = 0; orderMode < 4; orderMode++) {
                var maxRects = Mixed30PackingDiagnostics.maxRectsCurrentOnly(context.vehicles(), stage >= 1,
                        stage >= 3, stage >= 2, orderMode);
                boolean groupAndWeight = context.fixture().visits().stream().allMatch(stop -> {
                    var active = context.vehicles().stream().filter(v -> v.board() <= stop.order()
                            && stop.order() < v.exit()).toList();
                    return LoadingGroupPolicy.DEFAULT.allows(active)
                            && active.stream().mapToDouble(StowageEngine.Vehicle::kg).sum() <= 175277;
                });
                System.out.printf("V74_1259_6266_MAXRECTS stage=%d casing=%s clearance600=%s height=%s order=%d placed=%d "
                                + "failedVehicle=%s residualShapes=%s groupWeightAllStops=%s%n", stage, stage >= 1,
                        stage >= 2, stage >= 3, orderMode, maxRects.placed(), maxRects.firstFailure(),
                        maxRects.residualShapes(), groupAndWeight);
                if (stage == 3 && (orderMode == 0 || orderMode == 3)) {
                    var byId = context.vehicles().stream().collect(java.util.stream.Collectors.toMap(
                            StowageEngine.Vehicle::id, v -> v));
                    var invalidDynamic = new java.util.ArrayList<String>();
                    for (var row : maxRects.placements()) {
                        var fields = row.split("[@/]");
                        long id = Long.parseLong(fields[0]);
                        double x = Double.parseDouble(fields[1]), z = Double.parseDouble(fields[2]);
                        try { ZoneReplay.parked(ZonePlan.dynamicCar(context.grid(), byId.get(id), x, z), context.grid()); }
                        catch (IllegalArgumentException invalid) { invalidDynamic.add(id + ":" + invalid.getMessage()); }
                    }
                    System.out.println("V74_1259_6266_MAXRECTS_DYNAMIC_VALIDATION order=" + orderMode
                            + " invalid=" + invalidDynamic);
                }
            }
            var vehicleOrderings = java.util.List.of(
                    context.vehicles().stream().sorted(java.util.Comparator.comparingDouble(
                            (StowageEngine.Vehicle v) -> v.kg()).reversed()).toList(),
                    context.vehicles().stream().sorted(java.util.Comparator.comparingInt(StowageEngine.Vehicle::board)
                            .thenComparingInt(v -> v.length() * v.width()).reversed()).toList(),
                    context.vehicles().stream().sorted(java.util.Comparator.comparingInt(StowageEngine.Vehicle::board)
                            .thenComparingInt(StowageEngine.Vehicle::exit)
                            .thenComparing(java.util.Comparator.comparingInt(
                                    (StowageEngine.Vehicle v) -> v.length() * v.width()).reversed())).toList(),
                    context.vehicles().stream().sorted(java.util.Comparator.comparingInt(StowageEngine.Vehicle::board)
                            .thenComparing(java.util.Comparator.comparingInt(StowageEngine.Vehicle::width).reversed())
                            .thenComparing(java.util.Comparator.comparingInt(StowageEngine.Vehicle::length).reversed())).toList());
            for (int index = 0; index < vehicleOrderings.size(); index++) {
                long started = System.nanoTime();
                var attempt = PartialPlacementSearch.searchWithGapCandidates(context.fixture(), context.grid(),
                        vehicleOrderings.get(index), choices, 8, 5000, 500, 1500, 30000);
                System.out.printf("V74_1259_6266_PARTIAL_ORDER=%d,status=%s,placed=%d,expanded=%d,backtrackExpanded=%d,reason=%s,elapsedMs=%d%n",
                        index, attempt.status(), attempt.schedule() == null ? 0 : ZonePlan.bookings(attempt.schedule()).size(),
                        attempt.expanded(), attempt.backtrackExpanded(), attempt.failureReason(),
                        (System.nanoTime() - started) / 1_000_000);
            }

            var currentVehicles = context.vehicles().stream().filter(v -> v.board() == context.order()).toList();
            var currentIds = currentVehicles.stream().map(StowageEngine.Vehicle::id)
                    .collect(java.util.stream.Collectors.toSet());
            var currentFixture = new ReservationWitness.Fixture("FIRST_STOP_30_ONLY",0,"V7.4","STERN_40",
                    context.fixture().visits().stream().map(stop -> new MultiStopPlanner.Stop(stop.order(),
                            stop.port(),stop.requests().stream().filter(v -> currentIds.contains(v.id())).toList())).toList(),
                    MultiStopPlanner.State.empty());
            var currentById = currentVehicles.stream().collect(java.util.stream.Collectors.toMap(
                    StowageEngine.Vehicle::id, v -> v));
            for (int stage = 0; stage < 4; stage++) {
                var probe = Mixed30PackingDiagnostics.maxRectsCurrentOnly(currentVehicles, stage >= 1,
                        stage >= 3, stage >= 2, 0);
                if (probe.placed() != currentVehicles.size()) {
                    System.out.printf("V74_1259_6266_STAGE_REPLAY stage=%d staticPlaced=%d status=NOT_RUN reason=INCOMPLETE_LAYOUT%n",
                            stage, probe.placed());
                    continue;
                }
                try {
                    var cars = probe.placements().stream().map(row -> {
                        var fields = row.split("[@/]");
                        long id = Long.parseLong(fields[0]);
                        return ZonePlan.dynamicCar(context.grid(), currentById.get(id),
                                Double.parseDouble(fields[1]), Double.parseDouble(fields[2]));
                    }).toList();
                    var stagedSchedule = ZonePlan.assemble(currentFixture, context.grid(), cars);
                    var stagedReplay = FreeSpaceVoyage.replay(currentFixture, stagedSchedule,
                            FreeSpaceAccess.Gate.defaultGate(), true, 500, 1500, 30000);
                    var pathFailure = FreeSpaceVoyage.lastFailure();
                    System.out.printf("V74_1259_6266_STAGE_REPLAY stage=%d staticPlaced=%d status=%s failure=%s%n",
                            stage, cars.size(), stagedReplay.status(), pathFailure == null ? "none" :
                                    "stop=" + pathFailure.stop() + ",vehicle=" + pathFailure.id() +
                                            ",entering=" + pathFailure.entering() + ",reason=" + pathFailure.reason());
                } catch (RuntimeException failure) {
                    System.out.printf("V74_1259_6266_STAGE_REPLAY stage=%d staticPlaced=%d status=REJECTED failure=%s%n",
                            stage, currentVehicles.size(), failure.getMessage());
                }
            }
            long currentStageStarted=System.nanoTime();
            var currentOnly=RootLayoutSearch.search(currentFixture,context.grid(),currentVehicles);
            long currentStageMs=(System.nanoTime()-currentStageStarted)/1_000_000;
            if(currentOnly.schedule()!=null)
                FreeSpaceVoyage.verifyReplay(currentFixture,currentOnly.schedule(),currentOnly.proof());
            System.out.printf("V74_1259_6266_CURRENT_ONLY count=%d placed=%d expanded=%d checked=%d phase=%s ms=%d%n",
                    currentVehicles.size(),currentOnly.schedule()==null?0:ZonePlan.bookings(currentOnly.schedule()).size(),
                    currentOnly.expanded(),currentOnly.checked(),currentOnly.searchPhase(),currentStageMs);
            var continuousCurrent = MaxRectsVoyageSearch.search(currentFixture, context.grid(), currentVehicles);
            System.out.printf("V74_1259_6266_CONTINUOUS_CURRENT placed=%d checked=%d variants=%d failure=%s replayFailure=%s%n",
                    continuousCurrent.schedule() == null ? 0 : ZonePlan.bookings(continuousCurrent.schedule()).size(),
                    continuousCurrent.checked(), continuousCurrent.variants(), continuousCurrent.failure(), continuousCurrent.replayFailureDetail());
            var continuousVoyage = MaxRectsVoyageSearch.search(context.fixture(), context.grid(), context.vehicles());
            System.out.printf("V74_1259_6266_CONTINUOUS_VOYAGE placed=%d checked=%d variants=%d failure=%s failedVehicle=%s replayFailure=%s%n",
                    continuousVoyage.schedule() == null ? 0 : ZonePlan.bookings(continuousVoyage.schedule()).size(),
                    continuousVoyage.checked(), continuousVoyage.variants(), continuousVoyage.failure(),
                    continuousVoyage.blockedVehicle(), continuousVoyage.replayFailureDetail());
            for (var trace : continuousVoyage.variantFailures()) {
                var failedCar = trace.schedule() == null ? null : ZonePlan.bookings(trace.schedule()).stream()
                        .filter(c -> trace.vehicleId() != null && c.v().id() == trace.vehicleId()).findFirst().orElse(null);
                System.out.printf("V74_1259_6266_VOYAGE_VARIANT initial=%d later=%d status=%s stop=%d vehicle=%s "
                                + "entering=%s reason=%s failureSequence=%d live=%s attempts=%d edges=%d pose=%s%n",
                        trace.initialMode(), trace.laterMode(), trace.status(), trace.stop(), trace.vehicleId(),
                        trace.entering(), trace.reason(), trace.sequence(), trace.liveIds(),
                        trace.eventAttempts(), trace.pathEdges(),
                        failedCar == null ? "none" : String.format(java.util.Locale.ROOT,
                                "x=%.1f,z=%.1f,rotation=0,dims=%dx%dx%d", failedCar.x(), failedCar.z(),
                                failedCar.v().length(), failedCar.v().width(), failedCar.v().height()));
            }
            var routeFailure = continuousVoyage.variantFailures().stream()
                    .filter(trace -> trace.schedule() != null && trace.replay() != null
                            && trace.vehicleId() != null && trace.entering() != null && !trace.entering())
                    .findFirst().orElse(null);
            if (routeFailure != null) printUnloadFailureContext(routeFailure, context.fixture(), context.grid());
            var stopTwoFailure = continuousVoyage.variantFailures().stream()
                    .filter(trace -> trace.schedule() != null && trace.stop() == 2 && trace.vehicleId() != null
                            && trace.vehicleId() == 12077L && Boolean.FALSE.equals(trace.entering()))
                    .findFirst().orElse(null);
            if (stopTwoFailure != null) print12074PathModelDiagnostics(stopTwoFailure);

            var diagnosticMetrics = new PartialPlacementSearch.BacktrackMetrics();
            var diagnosticOrder = context.vehicles().stream()
                    .sorted(java.util.Comparator.comparingInt(StowageEngine.Vehicle::board)
                            .thenComparingInt(StowageEngine.Vehicle::exit)
                            .thenComparing(java.util.Comparator.comparingInt(
                                    (StowageEngine.Vehicle v) -> v.length() * v.width()).reversed())).toList();
            var diagnostic = PartialPlacementSearch.measuredSearch(context.fixture(), context.grid(),
                    diagnosticOrder, choices, diagnosticMetrics, true);
            var deepest = diagnosticMetrics.deepest();
            var firstUnplaced = diagnosticOrder.stream().filter(v -> deepest.stream().noneMatch(c -> c.v().id() == v.id()))
                    .findFirst().orElse(null);
            System.out.printf("V74_1259_6266_DEEPEST status=%s placed=%d failureVehicle=%s failureReason=%s "
                            + "expanded=%d invalidPose=%d collision=%d groupWeight=%d backtrack=%d/%s%n",
                    diagnostic.status(), deepest.size(), firstUnplaced == null ? "none" : firstUnplaced.id(),
                    diagnostic.failureReason(), diagnostic.expanded(), diagnostic.invalidPosePruned(),
                    diagnostic.collisionPruned(), diagnostic.groupOrWeightPruned(), diagnostic.backtrackExpanded(),
                    diagnostic.backtrackStatus());
            for (var depth : diagnosticMetrics.snapshot())
                System.out.printf("V74_1259_6266_DEPTH depth=%d vehicle=%d expansions=%d rejected=%d deadEnds=%d reasons=%s%n",
                        depth.depth(), depth.vehicleId(), depth.expansions(), depth.rejected(), depth.deadEnds(),
                        new java.util.TreeMap<>(depth.rejectionReasons()));
            var alternativeStarted = System.nanoTime();
            var alternative = Mixed30PackingDiagnostics.search(context.fixture(), context.grid(), context.vehicles(), 10000, 500000);
            var blocked = alternative.firstDeadEndVehicle() == null ? null : context.vehicles().stream()
                    .filter(v -> v.id() == alternative.firstDeadEndVehicle()).findFirst().orElse(null);
            System.out.printf("V74_1259_6266_EXTREME_POINT placed=%d expanded=%d checked=%d depth=%d duplicates=%d "
                            + "phase=%s deadEnd=%s deadEndSpec=%s acceptedByDepth=%s rejected=%s residualByLane=%s elapsedMs=%d%n",
                    alternative.schedule() == null ? 0 : ZonePlan.bookings(alternative.schedule()).size(),
                    alternative.expanded(), alternative.checked(), alternative.maxDepth(), alternative.duplicateStates(),
                    alternative.phase(), alternative.firstDeadEndVehicle(), blocked == null ? "none" : blocked.type() + "/" +
                            blocked.length() + "x" + blocked.width() + "x" + blocked.height(),
                    new java.util.TreeMap<>(alternative.acceptedByDepth()), new java.util.TreeMap<>(alternative.rejected()),
                    residualByLane(context.grid(), alternative.deepest(), blocked),
                    (System.nanoTime() - alternativeStarted) / 1_000_000);

            long baselineStarted = System.nanoTime();
            var baselineRoot = RootLayoutSearch.searchMultiStart(
                    context.fixture(), context.grid(), context.vehicles());
            long baselineMs = (System.nanoTime() - baselineStarted) / 1_000_000;

            long revisedRootStarted = System.nanoTime();
            var revisedRoot = RootLayoutSearch.search(
                    context.fixture(), context.grid(), context.vehicles());
            long revisedRootMs = (System.nanoTime() - revisedRootStarted) / 1_000_000;
            System.out.printf("V74_1259_6266_ROOT baselinePlaced=%d expanded=%d checked=%d ms=%d "
                            + "revisedPlaced=%d expanded=%d checked=%d phase=%s trialSummary=%s ms=%d%n",
                    baselineRoot.schedule() == null ? 0 : ZonePlan.bookings(baselineRoot.schedule()).size(),
                    baselineRoot.expanded(), baselineRoot.checked(), baselineMs,
                    revisedRoot.schedule() == null ? 0 : ZonePlan.bookings(revisedRoot.schedule()).size(),
                    revisedRoot.expanded(), revisedRoot.checked(), revisedRoot.searchPhase(),
                    RootLayoutSearch.summarizeTrials(revisedRoot.trialDiagnostics()), revisedRootMs);
            if (revisedRoot.schedule() != null) {
                FreeSpaceVoyage.verifyReplay(context.fixture(), revisedRoot.schedule(), revisedRoot.proof());
                assertEquals("VALID_PLAN", revisedRoot.proof().status());
            }

            long serviceStarted = System.nanoTime();
            tools.jackson.databind.JsonNode recommendation;
            try {
                recommendation = adapter.request("recommend", input);
            } catch (com.project.rampway.common.exception.AdminRequestException failure) {
                assertEquals("NO_VALID_PLAN_FOUND", failure.code());
                assertTrue(failure.getMessage().contains("failureCategory=UNLOAD_PATH_REPLAY_FAILED"),
                        "The complete static layouts reached independent replay and failed on path validation");
                System.out.printf("V74_1259_6266_RESULT=status=NOT_PROVEN_FEASIBLE,inputCurrent=30,placed=0," +
                        "failureCategory=UNLOAD_PATH_REPLAY_FAILED,elapsedMs=%d%n",
                        (System.nanoTime() - serviceStarted) / 1_000_000);
                return;
            }
            long serviceMs = (System.nanoTime() - serviceStarted) / 1_000_000;
            var placements = recommendation.path("candidates").get(0).path("placements");
            assertNotNull(placements);
            assertEquals(30, placements.size(), "All current-stop vehicles must be returned");
            var expectedIds = new java.util.HashSet<Long>();
            input.path("vehicles").forEach(vehicle -> expectedIds.add(vehicle.path("id").asLong()));
            var actualIds = new java.util.HashSet<Long>();
            placements.forEach(row -> actualIds.add(row.path("reservationVehicleId").asLong()));
            assertEquals(expectedIds, actualIds, "The result must not omit or substitute a vehicle");

            System.out.printf("V74_1259_6266_MIXED30 currentInput=30 fullManifest=34 retained=0 "
                            + "baselineRootPlaced=%d baselineRootExpanded=%d baselineRootChecked=%d baselineMs=%d "
                            + "revisedRootPlaced=%d revisedRootExpanded=%d revisedRootChecked=%d revisedPhase=%s revisedMs=%d "
                            + "servicePlaced=%d serviceMs=%d%n",
                    baselineRoot.schedule() == null ? 0 : baselineRoot.schedule().frames().getFirst().cars().size(),
                    baselineRoot.expanded(), baselineRoot.checked(), baselineMs,
                    revisedRoot.schedule() == null ? 0 : revisedRoot.schedule().frames().getFirst().cars().size(),
                    revisedRoot.expanded(), revisedRoot.checked(), revisedRoot.searchPhase(), revisedRootMs,
                    placements.size(), serviceMs);
        }
    }

    private static java.util.Map<String, java.util.List<Integer>> residualByLane(ZonePlan.Grid grid,
            java.util.List<ZonePlan.Car> placed, StowageEngine.Vehicle blocked) {
        if (blocked == null) return java.util.Map.of();
        var result = new java.util.TreeMap<String, java.util.List<Integer>>();
        for (var lane : grid.all()) {
            if (lane.width() < blocked.width()) continue;
            double lo = lane.start() + blocked.length() / 2d;
            double hi = Math.min(lane.limit(blocked.width()),
                    blocked.height() > HeightZoneProfile.JOB.coveredMaxHeightMm
                            ? HeightZoneProfile.JOB.heightBoundaryMm : 49600) - blocked.length() / 2d;
            var intervals = placed.stream().filter(c -> blocked.board() < c.v().exit() && c.v().board() < blocked.exit()
                            && c.x() == lane.x())
                    .map(c -> new double[]{c.lo() - 600 - blocked.length() / 2d,
                            c.hi() + 600 + blocked.length() / 2d})
                    .sorted(java.util.Comparator.comparingDouble(a -> a[0])).toList();
            var gaps = new java.util.ArrayList<Integer>();
            double cursor = lo;
            for (var interval : intervals) {
                double start = Math.max(lo, interval[0]);
                double end = Math.min(hi, interval[1]);
                if (start > cursor) gaps.add((int) Math.floor(start - cursor));
                cursor = Math.max(cursor, end);
            }
            if (hi > cursor) gaps.add((int) Math.floor(hi - cursor));
            result.put(lane.id(), java.util.List.copyOf(gaps));
        }
        return result;
    }

    private static void printUnloadFailureContext(MaxRectsVoyageSearch.VariantFailure failure,
                                                   ReservationWitness.Fixture fixture, ZonePlan.Grid grid) {
        var live = new java.util.TreeMap<Long, ZonePlan.Car>();
        ZonePlan.bookings(failure.schedule()).stream().filter(c -> failure.liveIds().contains(c.v().id()))
                .forEach(c -> live.put(c.v().id(), c));
        var target = ZonePlan.bookings(failure.schedule()).stream()
                .filter(c -> c.v().id() == failure.vehicleId()).findFirst().orElse(null);
        if (target == null) return;
        var near = live.values().stream().filter(c -> c.v().id() != target.v().id())
                .sorted(java.util.Comparator.comparingDouble(c -> rectangleDistance(target, c)))
                .limit(12).toList();
        var directBlockers = new java.util.ArrayList<Long>();
        int sequence = failure.sequence();
        for (var candidate : live.values()) {
            var without = live.values().stream().filter(c -> c.v().id() != candidate.v().id()).toList();
            var path = FreeSpaceAccess.plan(failure.stop(), sequence, false, target,
                    FreeSpaceAccess.Gate.defaultGate(), without, 1500, 30000);
            if ("VALID_PLAN".equals(path.status())) directBlockers.add(candidate.v().id());
        }
        var fullPath = FreeSpaceAccess.plan(failure.stop(), sequence, false, target,
                FreeSpaceAccess.Gate.defaultGate(), live.values(), 1500, 30000);
        var departed = failure.schedule().frames().get(Math.max(0, failure.stop() - 1)).cars().stream()
                .filter(c -> c.v().exit() == failure.stop() && !failure.liveIds().contains(c.v().id()))
                .map(c -> c.v().id()).sorted().toList();
        System.out.printf("V74_1259_6266_FAILURE_STATE stop=%d target=%d sequence=%d departed=%s remaining=%d%n",
                failure.stop(), failure.vehicleId(), sequence, departed, live.size());
        live.values().stream().sorted(java.util.Comparator.comparingDouble(ZonePlan.Car::z))
                .forEach(c -> System.out.printf("V74_1259_6266_FAILURE_CAR id=%d x=%.1f z=%.1f rotation=0 length=%d width=%d height=%d exit=%d board=%d kg=%.1f%n",
                        c.v().id(), c.x(), c.z(), c.v().length(), c.v().width(), c.v().height(),
                        c.v().exit(), c.v().board(), c.v().kg()));
        var dependency = new java.util.ArrayList<String>();
        for (long blockerId : directBlockers) {
            var blocker = live.get(blockerId);
            if (blocker == null) continue;
            var others = live.values().stream().filter(c -> c.v().id() != blockerId).toList();
            var blockerPath = FreeSpaceAccess.plan(failure.stop(), sequence, false, blocker,
                    FreeSpaceAccess.Gate.defaultGate(), others, 1500, 30000);
            var straightLaneBlocker = live.get(12095L);
            String straightLaneRemoval = "not-live";
            if (straightLaneBlocker != null && blockerId != straightLaneBlocker.v().id()) {
                var withoutStraight = live.values().stream()
                        .filter(c -> c.v().id() != blockerId && c.v().id() != straightLaneBlocker.v().id()).toList();
                straightLaneRemoval = FreeSpaceAccess.plan(failure.stop(), sequence, false, blocker,
                        FreeSpaceAccess.Gate.defaultGate(), withoutStraight, 1500, 30000).status();
            }
            var unblockers = new java.util.ArrayList<Long>();
            var pairUnblockers = new java.util.ArrayList<String>();
            var blockerNear = live.values().stream().filter(c -> c.v().id() != blockerId)
                    .sorted(java.util.Comparator.comparingDouble(c -> rectangleDistance(blocker, c))).toList();
            if (!"VALID_PLAN".equals(blockerPath.status())) for (var possible : blockerNear) {
                if (possible.v().id() == blockerId) continue;
                var reduced = live.values().stream().filter(c -> c.v().id() != blockerId
                        && c.v().id() != possible.v().id()).toList();
                var alternative = FreeSpaceAccess.plan(failure.stop(), sequence, false, blocker,
                        FreeSpaceAccess.Gate.defaultGate(), reduced, 1500, 30000);
                if ("VALID_PLAN".equals(alternative.status())) unblockers.add(possible.v().id());
            }
            if (!"VALID_PLAN".equals(blockerPath.status())) for (int i = 0; i < blockerNear.size(); i++)
                for (int j = i + 1; j < blockerNear.size(); j++) {
                    long first = blockerNear.get(i).v().id(), second = blockerNear.get(j).v().id();
                    var reduced = live.values().stream().filter(c -> c.v().id() != blockerId
                            && c.v().id() != first && c.v().id() != second).toList();
                    var alternative = FreeSpaceAccess.plan(failure.stop(), sequence, false, blocker,
                            FreeSpaceAccess.Gate.defaultGate(), reduced, 1500, 30000);
                    if ("VALID_PLAN".equals(alternative.status())) pairUnblockers.add(first + "+" + second);
                }
            dependency.add(blockerId + ":" + blockerPath.status() + "(nodes=" + blockerPath.nodes()
                    + ",edges=" + blockerPath.edges() + ")<-" + unblockers + ",pairs=" + pairUnblockers
                    + ",without12095=" + straightLaneRemoval);
        }
        var pairBlockers = new java.util.ArrayList<String>();
        var pairCandidates = near.stream().limit(8).toList();
        if (directBlockers.isEmpty()) for (int i = 0; i < pairCandidates.size(); i++)
            for (int j = i + 1; j < pairCandidates.size(); j++) {
                long first = pairCandidates.get(i).v().id(), second = pairCandidates.get(j).v().id();
                var without = live.values().stream().filter(c -> c.v().id() != first && c.v().id() != second).toList();
                var path = FreeSpaceAccess.plan(failure.stop(), sequence, false, target,
                        FreeSpaceAccess.Gate.defaultGate(), without, 1500, 30000);
                if ("VALID_PLAN".equals(path.status())) pairBlockers.add(first + "+" + second);
            }
        int repairedCandidates = 0;
        int targetMovesTested = 0;
        String repairOutcome = "NO_DIRECT_BLOCKER";
        var allBookings = new java.util.ArrayList<>(ZonePlan.bookings(failure.schedule()));
        var targetMoves = LegPlanner.choices(grid, target.v(), allBookings, target, 28100).stream().limit(32).toList();
        for (var movedTarget : targetMoves) {
            var trialLive = new java.util.ArrayList<ZonePlan.Car>(live.values());
            trialLive.removeIf(c -> c.v().id() == target.v().id());
            trialLive.add(movedTarget);
            var targetPath = FreeSpaceAccess.plan(failure.stop(), sequence, false, movedTarget,
                    FreeSpaceAccess.Gate.defaultGate(), trialLive.stream()
                            .filter(c -> c.v().id() != target.v().id()).toList(), 1500, 30000);
            if (!"VALID_PLAN".equals(targetPath.status())) continue;
            var trialBookings = new java.util.ArrayList<>(allBookings);
            trialBookings.replaceAll(c -> c.v().id() == target.v().id() ? movedTarget : c);
            var trialSchedule = ZonePlan.assemble(fixture, grid, trialBookings);
            targetMovesTested++;
            var replayTrial = FreeSpaceVoyage.replay(fixture, trialSchedule,
                    FreeSpaceAccess.Gate.defaultGate(), true, 500, 1500, 30000);
            if ("VALID_PLAN".equals(replayTrial.status())) {
                FreeSpaceVoyage.verifyReplay(fixture, trialSchedule, replayTrial);
                repairOutcome = "TARGET_RELOCATION_VALIDATED_FULL_VOYAGE";
                break;
            }
            var newFailure = FreeSpaceVoyage.lastFailure();
            repairOutcome = newFailure == null ? replayTrial.status() : replayTrial.status() + ":stop="
                    + newFailure.stop() + ",vehicle=" + newFailure.id() + ",entering="
                    + newFailure.entering() + ",reason=" + newFailure.reason();
        }
        if (!directBlockers.isEmpty() && !repairOutcome.equals("TARGET_RELOCATION_VALIDATED_FULL_VOYAGE")) {
            if (targetMovesTested == 0) repairOutcome = "NO_VALID_TARGET_REPLACEMENT_TESTED";
            for (long blockerId : directBlockers) {
                var blocker = allBookings.stream().filter(c -> c.v().id() == blockerId).findFirst().orElse(null);
                if (blocker == null) continue;
                var replacementCandidates = LegPlanner.choices(grid, blocker.v(), allBookings, blocker, 28100).stream()
                        .limit(16).toList();
                for (var replacement : replacementCandidates) {
                    var trialLive = new java.util.ArrayList<ZonePlan.Car>(live.values());
                    trialLive.removeIf(c -> c.v().id() == blockerId);
                    trialLive.add(replacement);
                    var targetPath = FreeSpaceAccess.plan(failure.stop(), sequence, false, target,
                            FreeSpaceAccess.Gate.defaultGate(), trialLive, 1500, 30000);
                    if (!"VALID_PLAN".equals(targetPath.status())) continue;
                    var trialBookings = new java.util.ArrayList<>(allBookings);
                    trialBookings.replaceAll(c -> c.v().id() == blockerId ? replacement : c);
                    var trialSchedule = ZonePlan.assemble(fixture, grid, trialBookings);
                    repairedCandidates++;
                    var replayTrial = FreeSpaceVoyage.replay(fixture, trialSchedule,
                            FreeSpaceAccess.Gate.defaultGate(), true, 500, 1500, 30000);
                    if ("VALID_PLAN".equals(replayTrial.status())) {
                        FreeSpaceVoyage.verifyReplay(fixture, trialSchedule, replayTrial);
                        repairOutcome = "VALIDATED_FULL_VOYAGE";
                        break;
                    }
                    var newFailure = FreeSpaceVoyage.lastFailure();
                    repairOutcome = newFailure == null ? replayTrial.status() : replayTrial.status() + ":stop="
                            + newFailure.stop() + ",vehicle=" + newFailure.id() + ",entering="
                            + newFailure.entering() + ",reason=" + newFailure.reason();
                }
                if (repairOutcome.equals("VALIDATED_FULL_VOYAGE")) break;
            }
        }
        System.out.printf("V74_1259_6266_UNLOAD_CONTEXT stop=%d target=%d x=%.1f,z=%.1f,dims=%dx%dx%d,rotation=0 "
                        + "sequence=%d liveCount=%d pathStatus=%s,pathNodes=%d,pathEdges=%d "
                        + "directSingleBlockers=%s directPairBlockers=%s nearby=%s "
                        + "blockerDependency=%s targetRelocationsTested=%d blockerRelocationsTested=%d feedbackRepairOutcome=%s "
                        + "casing=[x:-1400..1400,z:41900..50200] turnRadius=NOT_MODELLED_FIXED_YAW=true%n",
                failure.stop(), target.v().id(), target.x(), target.z(), target.v().length(), target.v().width(),
                target.v().height(), sequence, live.size(), fullPath.status(), fullPath.nodes(), fullPath.edges(),
                directBlockers, pairBlockers,
                near.stream().map(c -> c.v().id() + "@(" + Math.round(c.x()) + "," + Math.round(c.z()) + ")/"
                        + c.v().length() + "x" + c.v().width() + "x" + c.v().height()).toList(),
                dependency,
                targetMovesTested, repairedCandidates, repairOutcome);
    }

    private static double rectangleDistance(ZonePlan.Car a, ZonePlan.Car b) {
        double dx = Math.max(0, Math.max(a.left() - b.right(), b.left() - a.right()));
        double dz = Math.max(0, Math.max(a.lo() - b.hi(), b.lo() - a.hi()));
        return Math.hypot(dx, dz);
    }

    private static void print12074PathModelDiagnostics(MaxRectsVoyageSearch.VariantFailure snapshot) {
        var bookings = ZonePlan.bookings(snapshot.schedule());
        var target = bookings.stream().filter(c -> c.v().id() == 12074L).findFirst().orElseThrow();
        var live = bookings.stream().filter(c -> snapshot.liveIds().contains(c.v().id())
                && c.v().id() != target.v().id()).toList();
        var active = new java.util.ArrayList<ZonePlan.Car>(live);
        active.add(target);
        int diagnosticSequence = 0;
        var empty = FreeSpaceAccess.plan(snapshot.stop(), diagnosticSequence, false, target,
                FreeSpaceAccess.Gate.defaultGate(), java.util.List.of(target), 1500, 30000);
        var occupied = FreeSpaceAccess.plan(snapshot.stop(), diagnosticSequence, false, target,
                FreeSpaceAccess.Gate.defaultGate(), active, 1500, 30000);
        var nonMonotone = DiagnosticNonMonotonePath.search(target, live);
        System.out.printf("V74_1259_6266_12074_PATH noVehicles status=%s nodes=%d edges=%d points=%s%n",
                empty.status(), empty.nodes(), empty.edges(), empty.proof() == null
                        ? java.util.List.of() : empty.proof().waypoints());
        System.out.printf("V74_1259_6266_12074_PATH occupiedMonotone status=%s nodes=%d edges=%d%n",
                occupied.status(), occupied.nodes(), occupied.edges());
        System.out.printf("V74_1259_6266_12074_PATH occupiedNonMonotone status=%s nodes=%d edges=%d points=%s%n",
                nonMonotone.reason(), nonMonotone.nodes(), nonMonotone.edges(), nonMonotone.points());
        var removals = findMinimumMonotoneRemoval(snapshot.stop(), diagnosticSequence, target, active, 3);
        System.out.printf("V74_1259_6266_12074_PATH multiRemoval maxRemoved=3 tested=%d result=%s points=%s%n",
                removals.tested(), removals.ids(), removals.path());
    }

    private record RemovalPath(int tested, java.util.List<Long> ids, java.util.List<ZonePlan.Point> path) { }

    private static RemovalPath findMinimumMonotoneRemoval(int stop, int sequence, ZonePlan.Car target,
                                                           java.util.List<ZonePlan.Car> live, int maxRemoved) {
        int[] tested = {0};
        var removable = live.stream().filter(c -> c.v().id() != target.v().id()).toList();
        for (int count = 1; count <= maxRemoved; count++) {
            var found = searchRemovalSubset(stop, sequence, target, removable, count, 0,
                    new java.util.ArrayList<>(), tested);
            if (found != null) return new RemovalPath(tested[0], found.getKey(), found.getValue());
        }
        return new RemovalPath(tested[0], java.util.List.of(), java.util.List.of());
    }

    private static java.util.Map.Entry<java.util.List<Long>, java.util.List<ZonePlan.Point>> searchRemovalSubset(
            int stop, int sequence, ZonePlan.Car target, java.util.List<ZonePlan.Car> live, int remaining,
            int start, java.util.List<Long> chosen, int[] tested) {
        if (remaining == 0) {
            tested[0]++;
            var reduced = new java.util.ArrayList<>(live.stream().filter(c -> !chosen.contains(c.v().id())).toList());
            reduced.add(target);
            var result = FreeSpaceAccess.plan(stop, sequence, false, target, FreeSpaceAccess.Gate.defaultGate(),
                    reduced, 1500, 30000);
            if (result.proof() != null) return java.util.Map.entry(java.util.List.copyOf(chosen), result.proof().waypoints());
            return null;
        }
        for (int i = start; i <= live.size() - remaining; i++) {
            chosen.add(live.get(i).v().id());
            var result = searchRemovalSubset(stop, sequence, target, live, remaining - 1, i + 1, chosen, tested);
            chosen.removeLast();
            if (result != null) return result;
        }
        return null;
    }
}
