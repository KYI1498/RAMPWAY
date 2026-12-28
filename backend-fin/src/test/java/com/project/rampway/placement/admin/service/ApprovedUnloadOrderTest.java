package com.project.rampway.placement.admin.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ApprovedUnloadOrderTest {
    @Test void onlyCurrentBoundProofAtTheApprovedPositionSuppliesAnOrder() {
        var plans = mock(PlacementPlanRepository.class);
        var json = mock(JpaJson.class);
        var plan = mock(PlacementPlan.class);
        when(plan.getId()).thenReturn(42L);
        when(plan.getVoyageStopId()).thenReturn(8L);
        when(plan.getStatus()).thenReturn("APPROVED");
        when(plan.getApprovedAt()).thenReturn(Instant.EPOCH);
        when(plans.findById(42L)).thenReturn(Optional.of(plan));
        when(json.view(plan)).thenReturn(JsonMapper.builder().build().readTree("""
            {"revision":1,"validationResult":{"valid":true,"routeProof":{"planId":42,"planRevision":1,
            "events":[{"stopId":9,"reservationVehicleId":101,"action":"UNLOAD","verified":true,
            "rotationDeg":0,"xMm":1000,"yMm":2000,"actionOrder":2,"eventSequence":8}]}}}
            """));
        var position = mock(VehiclePlacement.class);
        when(position.getReservationVehicleId()).thenReturn(101L);
        when(position.getVesselDeckId()).thenReturn(1L);
        when(position.getXMm()).thenReturn(BigDecimal.valueOf(1000));
        when(position.getYMm()).thenReturn(BigDecimal.valueOf(2000));
        var latest = mock(PlacementPlan.class);
        when(latest.getId()).thenReturn(43L);
        when(latest.getVoyageStopId()).thenReturn(9L);
        when(latest.getStatus()).thenReturn("APPROVED");
        when(latest.getApprovedAt()).thenReturn(Instant.EPOCH.plusSeconds(1));
        when(plans.findByVoyageId(7L)).thenReturn(List.of(plan, latest));
        when(plans.findById(43L)).thenReturn(Optional.of(latest));
        when(json.view(latest)).thenReturn(JsonMapper.builder().build().readTree("""
            {"revision":1,"validationResult":{"valid":true,"routeProof":{"planId":43,"planRevision":1,"events":[]}}}
            """));
        var placements = mock(VehiclePlacementRepository.class);
        when(placements.findByPlacementPlanId(42L)).thenReturn(List.of(position));
        when(placements.findByPlacementPlanId(43L)).thenReturn(List.of(position));
        var service = new PlacementPlanService(plans, placements, null, null, null, null, json);
        assertEquals(new PlacementPlanService.UnloadOrder(42, 2, 8),
                service.approvedUnloadOrders(7, List.of(8L, 9L), Map.of(101L, position), 9).get(101L));
        assertTrue(service.approvedUnloadOrders(7, List.of(8L, 9L), Map.of(101L, position), 10).isEmpty());
        when(position.getXMm()).thenReturn(BigDecimal.valueOf(1001));
        assertTrue(service.approvedUnloadOrders(7, List.of(8L, 9L), Map.of(101L, position), 9).isEmpty());
    }
}
