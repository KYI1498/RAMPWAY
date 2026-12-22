package com.project.rampway.placement.admin.service;

import com.project.rampway.placement.entity.VehiclePlacement;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class OnboardPositionTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test void requiresMatchingApprovedDeckCoordinatesAndRotation() throws Exception {
        var approved = new VehiclePlacement();
        approved.setVesselDeckId(3L);
        approved.setXMm(new BigDecimal("12.50"));
        approved.setYMm(new BigDecimal("44"));
        var valid = json.readTree("{\"deckId\":3,\"xMm\":12.5,\"yMm\":44,\"rotationDeg\":0}");
        assertTrue(PlacementService.matchesApprovedPosition(valid, approved));
        assertFalse(PlacementService.matchesApprovedPosition(valid, null));
        assertFalse(PlacementService.matchesApprovedPosition(json.readTree(
                "{\"deckId\":3,\"xMm\":12.6,\"yMm\":44,\"rotationDeg\":0}"), approved));
        assertFalse(PlacementService.matchesApprovedPosition(json.readTree(
                "{\"deckId\":4,\"xMm\":12.5,\"yMm\":44,\"rotationDeg\":0}"), approved));
        assertFalse(PlacementService.matchesApprovedPosition(json.readTree(
                "{\"deckId\":3,\"xMm\":12.5,\"yMm\":44}"), approved));
    }
}
