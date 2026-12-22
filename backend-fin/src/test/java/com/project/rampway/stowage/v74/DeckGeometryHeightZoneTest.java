package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.HeightZone;
import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DeckGeometryHeightZoneTest {
    private static final HeightZone STERN = new HeightZone(
            "STERN_RESTRICTED", -6_400, 6_400, 30_120, 49_600,
            3_000, "STERN_40", null, null);
    private static final DeckGeometry GEOMETRY = new DeckGeometry(
            List.of(0.0), List.of(), List.of(STERN));

    private StowageEngine.Placement placement(int heightMm, double zMm, int lengthMm) {
        var vehicle = new StowageEngine.Vehicle(
                heightMm, VehicleType.MEDIUM, PriorityType.GENERAL,
                lengthMm, 1_800, heightMm, 2_000, 0, 1);
        return new StowageEngine.Placement(vehicle, 0, 0, zMm, 1);
    }

    @Test
    void heightAtThreeMetersIsAllowedInSternRestrictedArea() {
        assertTrue(GEOMETRY.allowsHeight(placement(3_000, 40_000, 4_000)));
    }

    @Test
    void heightAboveThreeMetersIsRejectedWhenFootprintOverlapsStern() {
        assertFalse(GEOMETRY.allowsHeight(placement(3_001, 40_000, 4_000)));
    }

    @Test
    void vehicleThatStraddlesTheZoneBoundaryIsSubjectToTheSternLimit() {
        assertFalse(GEOMETRY.allowsHeight(placement(3_001, 30_120, 1_000)));
        assertTrue(GEOMETRY.allowsHeight(placement(3_000, 30_120, 1_000)));
    }

    @Test
    void touchingTheBoundaryWithoutOverlappingDoesNotApplyTheSternLimit() {
        assertTrue(GEOMETRY.allowsHeight(placement(4_500, 29_620, 1_000)));
        assertFalse(GEOMETRY.allowsHeight(placement(4_500, 29_620.1, 1_000)));
    }

    @Test
    void engineRejectsVehiclesAboveTheDeckHeight() {
        var deck = new StowageEngine.Deck(
                12_800, 50_200, 4_500, 6_600, 600, 600,
                140_221.6, List.of(3_000));
        var tooTall = placement(4_501, 10_000, 4_000).vehicle();
        var result = new StowageEngine().plan(deck, 0, List.of(), List.of(tooTall), GEOMETRY);
        assertTrue(result.placements().isEmpty());
        assertTrue(result.rejected().stream().anyMatch(rejection -> rejection.id() == tooTall.id()));
    }
}

