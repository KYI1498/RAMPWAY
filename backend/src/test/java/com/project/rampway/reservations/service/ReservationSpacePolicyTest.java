package com.project.rampway.reservations.service;

import com.project.rampway.voyages.dto.VoyageDtos;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

// 온라인 화이트리스트와 도서민의 우선 구역, 공용 전환, 보호 중량을 검증한다.
class ReservationSpacePolicyTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private final ReservationSpacePolicy policy = new ReservationSpacePolicy(null, null, null, null, null, null, null, json,
            new ReservationLoadProperties(BigDecimal.valueOf(75), null), null);
    private final Instant now = Instant.parse("2026-12-15T00:00:00Z");

    @Test
    void offersWhitelistThenGeneralForApprovedOnlineVehicles() {
        assertEquals(List.of("WHITELIST", "GENERAL"), ReservationSpacePolicy.orderedPools(true, false));
        assertEquals(List.of("ISLAND_RESIDENT", "GENERAL"), ReservationSpacePolicy.orderedPools(false, true));
        assertEquals(List.of("WHITELIST", "ISLAND_RESIDENT", "GENERAL"),
                ReservationSpacePolicy.orderedPools(true, true));

        var full = new ReservationSpacePolicy.VehicleInput(4, "WHITELIST", 10, 10, 10,
                BigDecimal.valueOf(250), null, "RESERVED", "GENERAL");
        var occupied = new ReservationSpacePolicy.Occupied(0, null, null, List.of(full));
        assertFalse(fits("WHITELIST", occupied, 500));
        assertTrue(fits("GENERAL", occupied, 500));
    }

    @Test
    void keepsOtherPoolWeightAndReleasesOnlyUnusedProtection() {
        var protectedAreas = new ReservationSpacePolicy.Occupied(0, null, null, List.of());
        assertTrue(fits("WHITELIST", protectedAreas, 450));
        assertFalse(fits("GENERAL", protectedAreas, 450));

        var released = new ReservationSpacePolicy.Occupied(1, now, null, List.of());
        assertFalse(fits("WHITELIST", released, 450));
        assertTrue(fits("GENERAL", released, 450));
        assertTrue(fits("ISLAND_RESIDENT", released, 450));
    }

    @Test
    void loadedWhitelistVehicleStillConsumesItsFootprint() {
        var loaded = new ReservationSpacePolicy.VehicleInput(7, "WHITELIST", 10, 8, 10,
                BigDecimal.valueOf(100), null, "LOADED", "GENERAL");
        var occupied = new ReservationSpacePolicy.Occupied(0, null, null, List.of(loaded));
        // 1,000 mm² 중 100 mm²를 확보했으며 이미 80 mm²를 사용했다.
        assertFalse(fits("WHITELIST", occupied, 500));
    }

    @Test
    void summaryKeepsBaseAndTransferredAreaSeparate() {
        var general = ReservationSpacePolicy.budget("GENERAL", 1000, 40, 120, 300, true, true);
        assertEquals(700, general.base());
        assertEquals(140, general.transferredIn());
        assertEquals(840, general.effective());
        assertEquals(540, general.remaining());
        var whitelist = ReservationSpacePolicy.budget("WHITELIST", 1000, 40, 120, 300, true, true);
        assertEquals(60, whitelist.releasedToGeneral());
        assertEquals(40, whitelist.effective());
        assertEquals(0, whitelist.remaining());
    }

    @Test
    void unreleasedPoolsAndGeneralAssignmentsAreNotTransferredOrCountedTwice() {
        var general = ReservationSpacePolicy.budget("GENERAL", 1000, 0, 0, 100, false, false);
        var whitelist = ReservationSpacePolicy.budget("WHITELIST", 1000, 0, 0, 100, false, false);
        assertEquals(0, general.transferredIn());
        assertEquals(600, general.remaining());
        assertEquals(0, whitelist.used());
        assertEquals(100, whitelist.remaining());
    }

    private boolean fits(String pool, ReservationSpacePolicy.Occupied occupied, int weightBudget) {
        var settings = json.readTree("{\"whitelistReservedWeightKg\":250,\"islandResidentReservedWeightKg\":150}");
        var segment = new VoyageDtos.SegmentCapacity(1L, "OPEN", 10, 3, BigDecimal.valueOf(weightBudget),
                BigDecimal.valueOf(weightBudget), BigDecimal.valueOf(5000));
        var vehicle = new ReservationSpacePolicy.Policy(null, 90, BigDecimal.valueOf(250),
                1L, 2L, "GENERAL", LocalDate.of(2026, 12, 16));
        return policy.fits(pool, settings, 1000, vehicle, 1, segment, occupied, now);
    }
}
