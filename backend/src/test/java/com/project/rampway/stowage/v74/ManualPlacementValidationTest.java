package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ManualPlacementValidationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final StowageEngine.Vehicle car = new StowageEngine.Vehicle(
            1, VehicleType.SMALL, PriorityType.GENERAL, 4000, 1800, 2000, 2000, 0, 1);

    @Test void acceptsSafeMovedPosition() throws Exception {
        var rows = json.readTree("""
                [{"reservationVehicleId":1,"vesselDeckId":3,"xMm":6400,
                  "yMm":16000,"rotationDeg":0,"loadingOrder":1}]
                """);
        var proofs = new java.util.ArrayList<FreeSpaceAccess.Proof>();
        assertNull(ManualPlacementValidation.validate(3, 175277, List.of(car), rows, proofs));
        assertEquals(2, proofs.size());
        assertTrue(proofs.get(0).entering());
        assertFalse(proofs.get(1).entering());
    }

    @Test void rejectsOutsideDeckAndMissingVehicles() throws Exception {
        var outside = json.readTree("""
                [{"reservationVehicleId":1,"vesselDeckId":3,"xMm":100,
                  "yMm":16000,"rotationDeg":0,"loadingOrder":1}]
                """);
        assertEquals("BOUNDARY_HEIGHT_OR_CASING",
                ManualPlacementValidation.validate(3, 175277, List.of(car), outside));
        assertEquals("INVALID_VEHICLE_SET",
                ManualPlacementValidation.validate(3, 175277, List.of(car), json.readTree("[]")));
    }

    @Test void rejectsHeightRestrictedAndOverweightPositions() throws Exception {
        var tall = new StowageEngine.Vehicle(1, VehicleType.SMALL, PriorityType.GENERAL,
                4000, 1800, 3100, 2000, 0, 1);
        var rows = json.readTree("""
                [{"reservationVehicleId":1,"vesselDeckId":3,"xMm":3100,
                  "yMm":35000,"rotationDeg":0,"loadingOrder":1}]
                """);
        assertEquals("BOUNDARY_HEIGHT_OR_CASING",
                ManualPlacementValidation.validate(3, 175277, List.of(tall), rows));
        assertEquals("WEIGHT_OR_GROUP",
                ManualPlacementValidation.validate(3, 1000, List.of(car), rows));
    }
}
