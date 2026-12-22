package com.project.rampway.stowage.v74.adapter;

import com.project.rampway.stowage.v74.StowageEngine;
import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.HeightZone;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleGroup;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.validation.ManualPlacementValidation;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class HeavyTruckContractTest {
    private final ObjectMapper json = new ObjectMapper();
    private final StowageEngine.Vehicle truck18 = new StowageEngine.Vehicle(
            6, VehicleType.TRUCK_18T, PriorityType.GENERAL, 12610, 2490, 2870, 20000, 0, 1);
    private final StowageEngine.Vehicle truck25 = new StowageEngine.Vehicle(
            7, VehicleType.TRUCK_25T, PriorityType.GENERAL, 12630, 2495, 2980, 25000, 0, 1);

    @Test void heightAndGroupLimitsUseActualTruckDimensions() {
        var geometry = new DeckGeometry(List.of(0.0), List.of(), List.of(
                new HeightZone("STERN_RESTRICTED", -6400, 6400, 30120, 50200, 3000, "STERN_40", null, null)));
        for (var truck : List.of(truck18, truck25)) {
            assertTrue(geometry.allowsHeight(new StowageEngine.Placement(truck, 0, 0, 40000, 1)));
            assertEquals(VehicleGroup.HEAVY_SPECIAL, VehicleGroup.of(truck.type()));
        }
        assertTrue(LoadingGroupPolicy.DEFAULT.allows(List.of(truck18, truck25)));
        var third = new StowageEngine.Vehicle(8, VehicleType.TRUCK_18T, PriorityType.GENERAL,
                12610, 2490, 2870, 20000, 0, 1);
        assertFalse(LoadingGroupPolicy.DEFAULT.allows(List.of(truck18, truck25, third)));
    }

    @Test void inputWidthsProduceCandidatesWithoutReducingClearance() {
        var legacy = com.project.rampway.stowage.v74.voyage.LegPlanner.gridForVehicles(
                3, 4, 24000, 0, List.of(truck18));
        assertEquals(com.project.rampway.stowage.v74.voyage.LegPlanner.grid(3, 4, 24000, 0), legacy);
        var wide = com.project.rampway.stowage.v74.voyage.LegPlanner.gridForVehicles(
                3, 4, 24000, 0, List.of(truck18, truck25));
        for (var truck : List.of(truck18, truck25)) {
            assertFalse(com.project.rampway.stowage.v74.voyage.LegPlanner.choices(
                    wide, truck, List.of(), null, 28100).isEmpty());
        }
        for (var lanes : List.of(wide.bow(), wide.stern())) {
            for (int i = 0; i < lanes.size(); i++) {
                var lane = lanes.get(i);
                assertTrue(Math.abs(lane.x()) + lane.width() / 2.0 <= 5800);
                if (i > 0) {
                    var prev = lanes.get(i - 1);
                    assertTrue(lane.x() - prev.x() - (lane.width() + prev.width()) / 2.0 >= 600);
                }
            }
        }
    }

    @Test void existingNarrowVehiclesRetainTheirGrid() {
        var car = new StowageEngine.Vehicle(1, VehicleType.MEDIUM, PriorityType.GENERAL,
                5460, 1900, 1495, 2050, 0, 1);
        assertEquals(com.project.rampway.stowage.v74.voyage.LegPlanner.grid(3, 4, 24000, 0),
                com.project.rampway.stowage.v74.voyage.LegPlanner.gridForVehicles(3, 4, 24000, 0, List.of(car)));
    }

    @Test void manualValidationChecksClearancePathsAndMeasuredWeight() throws Exception {
        var rows = json.readTree("""
                [{"reservationVehicleId":6,"vesselDeckId":3,"xMm":3100,"yMm":15000,"rotationDeg":0,"loadingOrder":1},
                 {"reservationVehicleId":7,"vesselDeckId":3,"xMm":9700,"yMm":15000,"rotationDeg":0,"loadingOrder":2}]
                """);
        assertNull(ManualPlacementValidation.validate(3, 175277, List.of(truck18, truck25), rows));
        assertEquals("WEIGHT_OR_GROUP", ManualPlacementValidation.validate(3, 44999, List.of(truck18, truck25), rows));
        ((tools.jackson.databind.node.ObjectNode) rows.get(1)).put("xMm", 3300);
        assertEquals("VEHICLE_CLEARANCE", ManualPlacementValidation.validate(3, 175277, List.of(truck18, truck25), rows));
    }
}
