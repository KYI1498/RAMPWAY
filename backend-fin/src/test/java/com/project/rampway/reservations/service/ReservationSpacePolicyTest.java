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
    private final ReservationSpacePolicy policy = new ReservationSpacePolicy(null, null, json,
            new ReservationLoadProperties(BigDecimal.valueOf(75), null));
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
    void allocatesLogicalAreaAsTenTwentyAndSeventyPercentWithoutIntegerRounding() {
        var empty = new ReservationSpacePolicy.Occupied(0, null, null, List.of());
        assertEquals(new BigDecimal("0.70"), policy.remainingAreaForPool("WHITELIST", 7, empty, false, false));
        assertEquals(new BigDecimal("1.40"), policy.remainingAreaForPool("ISLAND_RESIDENT", 7, empty, false, false));
        assertEquals(new BigDecimal("4.90"), policy.remainingAreaForPool("GENERAL", 7, empty, false, false));
    }

    @Test
    void priorityQuotaIsNotAMaximumAndFallbackUsesOnlyGeneralSpace() {
        var usedPriorityQuotas = new ReservationSpacePolicy.Occupied(0, null, null, List.of(
                vehicle(1, "WHITELIST", 100), vehicle(2, "ISLAND_RESIDENT", 200)));
        assertEquals(new BigDecimal("0.00"), policy.remainingAreaForPool("WHITELIST", 1000,
                usedPriorityQuotas, false, false));
        assertEquals(new BigDecimal("700.00"), policy.remainingAreaForPool("GENERAL", 1000,
                usedPriorityQuotas, false, false));
        var poolsUsedOnce = new ReservationSpacePolicy.Occupied(0, null, null, List.of(
                vehicle(1, "WHITELIST", 100), vehicle(2, "ISLAND_RESIDENT", 200),
                vehicle(3, "GENERAL", 100)));
        assertEquals(new BigDecimal("600.00"), policy.remainingAreaForPool("GENERAL", 1000,
                poolsUsedOnce, false, false));

        var noWeightReservation = json.readTree("{}");
        var largerThanWhitelistQuota = new ReservationSpacePolicy.Policy(null, 101, BigDecimal.ONE,
                1L, 2L, "GENERAL", LocalDate.of(2026, 12, 16));
        var segment = new VoyageDtos.SegmentCapacity(1L, "OPEN", 10, 3, BigDecimal.valueOf(1000),
                BigDecimal.valueOf(1000), BigDecimal.valueOf(5000));
        assertFalse(policy.fits("WHITELIST", noWeightReservation, 1000, largerThanWhitelistQuota,
                0, segment, usedPriorityQuotas, now));
        assertTrue(policy.fits("GENERAL", noWeightReservation, 1000, largerThanWhitelistQuota,
                0, segment, usedPriorityQuotas, now));
        // 101 mm² is evaluated whole against GENERAL. There is no split across pools.
    }

    @Test
    void whitelistReleaseMakesOnlyItsUnusedBalanceAvailableAndNeverAddsAnExtraTenPercent() {
        var exactlyUsed = new ReservationSpacePolicy.Occupied(0, now, null,
                List.of(vehicle(1, "WHITELIST", 100)));
        var halfUsed = new ReservationSpacePolicy.Occupied(0, now, null,
                List.of(vehicle(1, "WHITELIST", 50)));
        assertEquals(new BigDecimal("700.00"), policy.remainingAreaForPool("GENERAL", 1000,
                exactlyUsed, true, false));
        assertEquals(new BigDecimal("750.00"), policy.remainingAreaForPool("GENERAL", 1000,
                halfUsed, true, false));
    }

    @Test
    void quotaUseIsIndependentForEachVoyageSegment() {
        var firstSegment = new ReservationSpacePolicy.Occupied(1, null, null,
                List.of(vehicle(1, "WHITELIST", 100)));
        var laterSegment = new ReservationSpacePolicy.Occupied(2, null, null, List.of());
        assertEquals(new BigDecimal("0.00"), policy.remainingAreaForPool("WHITELIST", 1000,
                firstSegment, false, false));
        assertEquals(new BigDecimal("100.00"), policy.remainingAreaForPool("WHITELIST", 1000,
                laterSegment, false, false));
    }

    private ReservationSpacePolicy.VehicleInput vehicle(long id, String pool, int area) {
        return new ReservationSpacePolicy.VehicleInput(id, pool, area, 1, 100,
                BigDecimal.ONE, null, "RESERVED", "GENERAL");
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
