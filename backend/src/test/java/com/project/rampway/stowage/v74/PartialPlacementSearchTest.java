package com.project.rampway.stowage.v74;

import java.util.*;
import org.junit.jupiter.api.Test;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static org.junit.jupiter.api.Assertions.*;

class PartialPlacementSearchTest {
    private static ReservationWitness.Fixture fixture(List<Vehicle> vehicles) {
        return new ReservationWitness.Fixture("beam-order-regression", 0, "V7.4", "STERN_40",
                List.of(new MultiStopPlanner.Stop(0, "board", vehicles),
                        new MultiStopPlanner.Stop(1, "first-exit", List.of()),
                        new MultiStopPlanner.Stop(2, "last-exit", List.of())),
                MultiStopPlanner.State.empty());
    }

    private static Car pose(Grid grid, Vehicle vehicle, double x, double z) {
        return ZonePlan.car(grid, vehicle, x, z, grid.all().stream().map(Segment::x).toList().indexOf(x));
    }

    @Test
    void backtracksAnEarlierTemporaryVehicleToFitTheLastVehicle() {
        var grid = new Grid(49600,
                ZonePlan.lanes("B", 6600, 49600, List.of(1000), List.of(0d)), List.of());
        var first = new Vehicle(41, VehicleType.SMALL, PriorityType.GENERAL,
                2000, 1000, 1000, 1000, 0, 2);
        var middle = new Vehicle(42, VehicleType.SMALL, PriorityType.GENERAL,
                2000, 1000, 1000, 1000, 0, 2);
        var last = new Vehicle(43, VehicleType.SMALL, PriorityType.GENERAL,
                2000, 1000, 1000, 1000, 0, 2);
        var fixture = fixture(List.of(first, middle, last));
        var choices = Map.of(
                first.id(), List.of(pose(grid, first, 0, 8000), pose(grid, first, 0, 18000)),
                middle.id(), List.of(pose(grid, middle, 0, 12000)),
                last.id(), List.of(pose(grid, last, 0, 8000)));

        var result = PartialPlacementSearch.search(fixture, grid, List.of(first, middle, last),
                choices, 1, 100, 100, 100, 1000);

        assertEquals("VALID_PLAN", result.status());
        assertEquals("FOUND_VALID_PLAN", result.backtrackStatus());
        assertTrue(result.lastVehicleEntered());
        assertEquals(List.of(first.id()), result.reallocatedVehicleIds());
        assertEquals(18000, result.schedule().frames().getFirst().cars().stream()
                .filter(car -> car.v().id() == first.id()).findFirst().orElseThrow().z());
        assertTrue(Double.parseDouble(result.beforePeakCenterScore())
                > Double.parseDouble(result.afterPeakCenterScore()));
        assertNotEquals("N/A", result.afterPeakCenterScore());
        FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.replay());
    }

    @Test
    void candidatesBeyondTheOldPrefixCanPreserveAValidatedSolution() {
        var grid = new Grid(49600,
                ZonePlan.lanes("B", 6600, 49600, List.of(1000, 1000), List.of(-1500d, 1500d)), List.of());
        var anchor = new Vehicle(1, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 2);
        var middle = new Vehicle(2, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 1);
        var tail = new Vehicle(3, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 2);
        var fixture = fixture(List.of(anchor, middle, tail));
        var choices = new LinkedHashMap<Long, List<Car>>();
        choices.put(anchor.id(), List.of(pose(grid, anchor, -1500, 8000)));
        choices.put(middle.id(), List.of(
                pose(grid, middle, -1500, 12000), pose(grid, middle, -1500, 12100),
                pose(grid, middle, -1500, 12200), pose(grid, middle, -1500, 12300),
                pose(grid, middle, 1500, 12000)));
        choices.put(tail.id(), List.of(pose(grid, tail, -1500, 12000)));

        var oldPrefix = new LinkedHashMap<Long, List<Car>>(choices);
        oldPrefix.put(middle.id(), choices.get(middle.id()).subList(0, 4));
        var prefixResult = PartialPlacementSearch.search(fixture, grid, List.of(anchor, middle, tail),
                oldPrefix, 1, 100, 100, 100, 1000);
        assertNull(prefixResult.schedule());
        assertEquals("3", prefixResult.failureVehicleId());
        assertEquals(1, prefixResult.failureBeamSize());
        assertEquals(1, prefixResult.failureCandidateCount());
        assertEquals(List.of(middle.id()), prefixResult.failureCandidates().getFirst()
                .stateAttempts().getFirst().collisionVehicleIds());

        var complete = PartialPlacementSearch.search(fixture, grid, List.of(anchor, middle, tail),
                choices, 1, 100, 100, 100, 1000);
        assertEquals("VALID_PLAN", complete.status());
        assertNotNull(complete.schedule());
        FreeSpaceVoyage.verifyReplay(fixture, complete.schedule(), complete.replay());
        assertEquals(3, complete.schedule().frames().getFirst().cars().size());
    }

    @Test
    void reportsPerCandidateCollisionVehicleIdsAtTheFailedStage() {
        var grid = new Grid(49600,
                ZonePlan.lanes("B", 6600, 49600, List.of(1000), List.of(0d)), List.of());
        var parked = new Vehicle(11, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 2);
        var rejected = new Vehicle(12, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 1);
        var fixture = fixture(List.of(parked, rejected));
        var choices = Map.of(parked.id(), List.of(pose(grid, parked, 0, 12000)),
                rejected.id(), List.of(pose(grid, rejected, 0, 12000)));

        var result = PartialPlacementSearch.search(fixture, grid, List.of(parked, rejected),
                choices, 1, 10, 10, 10, 100);
        assertEquals("CANDIDATE_SPACE_EXHAUSTED", result.status());
        assertEquals(1, result.failureBeamSize());
        assertEquals(1, result.failureCandidateCount());
        var attempt = result.failureCandidates().getFirst().stateAttempts().getFirst();
        assertEquals("LANE_OR_CLEARANCE_COLLISION", attempt.rejectionReason());
        assertEquals(List.of(parked.id()), attempt.collisionVehicleIds());
    }

    @Test
    void reportsWhenEightBeamStatesDifferOnlyBySmallPositionShifts() {
        var grid = new Grid(49600,
                ZonePlan.lanes("B", 6600, 49600, List.of(1000), List.of(0d)), List.of());
        var parked = new Vehicle(31, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 1);
        var rejected = new Vehicle(32, VehicleType.SMALL, PriorityType.GENERAL, 1000, 1000, 1000, 1000, 0, 1);
        var fixture = fixture(List.of(parked, rejected));
        var alternatives = new ArrayList<Car>();
        for(int offset=0;offset<8;offset++)alternatives.add(pose(grid,parked,0,12000+offset));
        var choices = Map.of(parked.id(), alternatives,
                rejected.id(), List.of(pose(grid,rejected,0,12003)));

        var result = PartialPlacementSearch.search(fixture, grid, List.of(parked, rejected),
                choices, 8, 100, 100, 100, 1000);

        assertEquals("CANDIDATE_SPACE_EXHAUSTED", result.status());
        assertEquals(8, result.failureBeamDiversity().size());
        assertEquals(8, result.failureBeamDiversity().exactUniqueLayouts());
        assertTrue(result.failureBeamDiversity().meanCenterShiftMm() < 5);
        assertTrue(result.failureBeamDiversity().maxCenterShiftMm() < 8);
    }

    @Test
    void generatesCandidatesAtTheExact600MillimeterGapFromPlacedCars() {
        var grid = new Grid(49600,
                ZonePlan.lanes("B", 6600, 49600, List.of(1000), List.of(0d)), List.of());
        var parked = new Vehicle(21, VehicleType.SMALL, PriorityType.GENERAL, 3000, 1000, 1000, 1000, 0, 1);
        var incoming = new Vehicle(22, VehicleType.SMALL, PriorityType.GENERAL, 3000, 1000, 1000, 1000, 0, 1);
        var fixture = fixture(List.of(parked, incoming));
        var anchorPose = pose(grid, parked, 0, 12000);
        var gapCandidates = LegPlanner.choices(grid, incoming, List.of(anchorPose), null, 28100);
        assertTrue(gapCandidates.stream().anyMatch(c ->
                Math.abs(c.z() - anchorPose.z()) - (c.v().length() + anchorPose.v().length()) / 2d == 600d));
        var choices = Map.of(parked.id(), List.of(anchorPose),
                incoming.id(), List.of(pose(grid, incoming, 0, 12000)));

        var result = PartialPlacementSearch.searchWithGapCandidates(fixture, grid, List.of(parked, incoming),
                choices, 8, 100, 100, 100, 1000);

        assertEquals("VALID_PLAN", result.status());
        FreeSpaceVoyage.verifyReplay(fixture, result.schedule(), result.replay());
        var cars = result.schedule().frames().getFirst().cars();
        assertEquals(2, cars.size());
        assertTrue(Math.abs(cars.get(0).z() - cars.get(1).z())
                - (cars.get(0).v().length() + cars.get(1).v().length()) / 2d >= 600d);
    }
}
