package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.voyage.RetainedPlacementPlanner;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RetainedUnloadPathRegressionTest {
    @Test void keepsUnloadingAccessWhenAddingTheThirdArrival() {
        var json = new ObjectMapper();
        var input = json.readTree("""
                {"currentStopOrder":2,"retainedPositions":{
                  "11851":{"deckId":1,"xMm":8750.0,"yMm":28100.0,"rotationDeg":0},
                  "11855":{"deckId":1,"xMm":11250.0,"yMm":28100.0,"rotationDeg":0},
                  "11859":{"deckId":1,"xMm":1550.0,"yMm":27510.0,"rotationDeg":0}},
                 "vehicles":[{"id":11851,"alightingStopOrder":3},
                  {"id":11855,"alightingStopOrder":3},{"id":11859,"alightingStopOrder":3},
                  {"id":11852,"alightingStopOrder":4},{"id":11856,"alightingStopOrder":4},
                  {"id":11860,"alightingStopOrder":4}]}
                """);
        var vehicles = List.of(
                new StowageEngine.Vehicle(11851, VehicleType.TRUCK_1T, PriorityType.WHITELIST, 5135, 1740, 1970, 2300, 1, 2),
                new StowageEngine.Vehicle(11855, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1495, 2050, 1, 2),
                new StowageEngine.Vehicle(11859, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1495, 2050, 1, 2),
                new StowageEngine.Vehicle(11852, VehicleType.TRUCK_1T, PriorityType.WHITELIST, 5135, 1740, 1970, 2300, 1, 3),
                new StowageEngine.Vehicle(11856, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1495, 2050, 1, 3),
                new StowageEngine.Vehicle(11860, VehicleType.MEDIUM, PriorityType.GENERAL, 5460, 1900, 1495, 2050, 1, 3));
        var planner = new RetainedPlacementPlanner(1, 1, 175277, vehicles, input, json);
        var solution = planner.solve();
        assertNotNull(solution);
        var rows = planner.placements(solution);
        assertEquals(6, rows.size());
        assertNull(planner.validate(rows));
        for (var row : rows) {
            var original = input.path("retainedPositions").path(row.path("reservationVehicleId").asString());
            if (original.isMissingNode()) continue;
            assertTrue(row.path("isFixed").asBoolean());
            assertEquals(0, row.path("xMm").decimalValue().compareTo(original.path("xMm").decimalValue()));
            assertEquals(0, row.path("yMm").decimalValue().compareTo(original.path("yMm").decimalValue()));
        }
    }
}