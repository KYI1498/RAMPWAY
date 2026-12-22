package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.voyage.RetainedPlacementPlanner;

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
        assertEquals("BOARDING_PATH_OR_GEOMETRY", planner().validate(collision));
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
}
