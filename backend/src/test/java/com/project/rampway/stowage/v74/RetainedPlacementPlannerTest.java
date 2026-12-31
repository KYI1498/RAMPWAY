package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RetainedPlacementPlannerTest {
    private final ObjectMapper json = new ObjectMapper();
    private final List<StowageEngine.Vehicle> vehicles = List.of(
            new StowageEngine.Vehicle(1, VehicleType.SMALL, PriorityType.GENERAL, 4000, 1800, 2000, 2000, 1, 2),
            new StowageEngine.Vehicle(2, VehicleType.SMALL, PriorityType.GENERAL, 4000, 1800, 2000, 2000, 1, 3));
    private RetainedPlacementPlanner planner() {
        var input = json.readTree("""
                {"currentStopOrder":2,"vehicles":[{"id":1,"alightingStopOrder":2},
                {"id":2,"alightingStopOrder":3}],"retainedPositions":{
                "1":{"deckId":3,"xMm":4050,"yMm":28100,"rotationDeg":0}}}
                """);
        return new RetainedPlacementPlanner(3, 1, 175277, vehicles, input, json);
    }
    @Test void keepsDueButStillLoadedVehicleAndChecksNewBoarding() {
        var rows = json.readTree("""
                [{"reservationVehicleId":1,"deckId":3,"xMm":4050,"yMm":28100,
                  "rotationDeg":0,"isFixed":true,"loadingOrder":1},
                 {"reservationVehicleId":2,"deckId":3,"xMm":8750,"yMm":28100,
                  "rotationDeg":0,"isFixed":false,"loadingOrder":2}]
                """);
        assertNull(planner().validate(rows));
    }
    @Test void rejectsMovementOmissionAndClearanceViolation() {
        assertEquals("INCOMPLETE_VEHICLE_SET", planner().validate(json.readTree("[]")));
        var moved = json.readTree("""
                [{"reservationVehicleId":1,"deckId":3,"xMm":4051,"yMm":28100,
                  "rotationDeg":0,"isFixed":true,"loadingOrder":1},
                 {"reservationVehicleId":2,"deckId":3,"xMm":8750,"yMm":28100,
                  "rotationDeg":0,"loadingOrder":2}]
                """);
        assertEquals("FIXED_POSITION", planner().validate(moved));
        var collision = json.readTree("""
                [{"reservationVehicleId":1,"deckId":3,"xMm":4050,"yMm":28100,
                  "rotationDeg":0,"isFixed":true,"loadingOrder":1},
                 {"reservationVehicleId":2,"deckId":3,"xMm":4050,"yMm":28100,
                  "rotationDeg":0,"loadingOrder":2}]
                """);
        // A still-onboard fixed vehicle remains an obstacle. A verified current discharge
        // may free its position, so use a later alighting stop for this collision case.
        var retainedInput = json.readTree("""
                {"currentStopOrder":1,"vehicles":[{"id":1,"alightingStopOrder":2},
                  {"id":2,"alightingStopOrder":3}],"retainedPositions":{
                  "1":{"deckId":3,"xMm":4050,"yMm":28100,"rotationDeg":0}}}
                """);
        var retained = new RetainedPlacementPlanner(3, 1, 175277, vehicles, retainedInput, json);
        assertEquals("BOARDING_PATH_OR_GEOMETRY", retained.validate(collision));
    }
    @Test void searchPreservesConfirmedPose() {
        var planner = planner();
        var solution = planner.solve();
        assertNotNull(solution);
        var rows = planner.placements(solution);
        assertNull(planner.validate(rows));
        assertEquals(4050, rows.get(0).path("xMm").asInt());
        assertEquals(28100, rows.get(0).path("yMm").asInt());
        assertTrue(rows.get(0).path("isFixed").asBoolean());
    }

    @Test void constrainedVehicle11937IsTriedBeforeTheLegacyOrderOnTheSameSyntheticInput() {
        var constrained = new StowageEngine.Vehicle(11937, VehicleType.BUS, PriorityType.GENERAL,
                11395, 2500, 3780, 8000, 1, 2);
        var ordinary = new StowageEngine.Vehicle(11938, VehicleType.SMALL, PriorityType.GENERAL,
                4000, 1800, 1500, 10000, 1, 2);
        var manifest = List.of(constrained, ordinary);
        var input = json.readTree("""
                {"currentStopOrder":1,"vehicles":[
                  {"id":11937,"alightingStopOrder":2},{"id":11938,"alightingStopOrder":2}],
                 "retainedPositions":{}}
                """);

        var legacy = new RetainedPlacementPlanner(3, 1, 175277, manifest, input, json);
        var constrainedFirst = new RetainedPlacementPlanner(3, 1, 175277, manifest, input, json);
        var legacySolution = legacy.solveWithOriginalOrderForComparison();
        var newSolution = constrainedFirst.solve();

        assertNotNull(legacySolution);
        assertNotNull(newSolution);
        assertEquals(List.of(11938L,11937L), legacy.plannedSearchOrder());
        assertEquals(11937L, constrainedFirst.plannedSearchOrder().getFirst());
        assertNull(legacy.validate(legacy.placements(legacySolution)));
        assertNull(constrainedFirst.validate(constrainedFirst.placements(newSolution)));
    }

    @Test void checksOnlyVehiclesDueToUnloadAndKeepsLaterAlightersOnDeck() {
        var due = new StowageEngine.Vehicle(11, VehicleType.SMALL, PriorityType.GENERAL,
                4000, 1800, 2000, 2000, 1, 2);
        var retained = new StowageEngine.Vehicle(12, VehicleType.SMALL, PriorityType.GENERAL,
                4000, 1800, 2000, 2000, 1, 4);
        var input = json.readTree("""
                {"currentStopOrder":2,"vehicles":[
                  {"id":11,"alightingStopOrder":2},{"id":12,"alightingStopOrder":4}],
                 "retainedPositions":{
                  "11":{"deckId":3,"xMm":6400,"yMm":12000,"rotationDeg":0},
                  "12":{"deckId":3,"xMm":6400,"yMm":28000,"rotationDeg":0}}}
                """);
        var planner = new RetainedPlacementPlanner(3, 2, 175277, List.of(due, retained), input, json);
        assertNotNull(planner.solve());
    }

    // Representative dimensions for the two ordinary vehicles; whitelist dimensions are supplied.
    @Test void plansCurrentWhitelistAfterReleaseWithoutMovingRetainedVehicle() {
        var manifest = List.of(
                new StowageEngine.Vehicle(11823, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1800, 1900, 1, 4),
                new StowageEngine.Vehicle(11825, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1800, 1900, 2, 4),
                new StowageEngine.Vehicle(11854, VehicleType.TRUCK_5T, PriorityType.WHITELIST, 8660, 2420, 2660, 8000, 2, 4),
                new StowageEngine.Vehicle(11855, VehicleType.TRUCK_1T, PriorityType.WHITELIST, 5135, 1740, 1970, 2200, 2, 4));
        var input = json.readTree("""
                {"currentStopOrder":2,"whitelistReleased":true,"vehicles":[
                  {"id":11823,"alightingStopOrder":4},{"id":11825,"alightingStopOrder":4},
                  {"id":11854,"alightingStopOrder":4},{"id":11855,"alightingStopOrder":4}],
                 "retainedPositions":{"11823":{"deckId":1,"xMm":7622,"yMm":23665,"rotationDeg":0}}}
                """);
        var planner = new RetainedPlacementPlanner(1, 1, 175277, manifest, input, json);
        var solution = planner.solve();
        assertNotNull(solution);
        var rows = planner.placements(solution);
        assertEquals(4, rows.size());
        assertNull(planner.validate(rows));
        assertEquals(7622, rows.get(0).path("xMm").asInt());
        assertEquals(23665, rows.get(0).path("yMm").asInt());
    }
}
