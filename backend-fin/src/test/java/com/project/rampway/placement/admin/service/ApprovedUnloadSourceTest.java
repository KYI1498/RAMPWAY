package com.project.rampway.placement.admin.service;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApprovedUnloadSourceTest {
    private final JsonMapper mapper = JsonMapper.builder().build();

    @Test
    void selectsBoundHistoricalProofWhenNewerPlanHasNoUnloadEvent() {
        var plans = mock(PlacementPlanRepository.class);
        var placements = mock(VehiclePlacementRepository.class);
        var json = mock(JpaJson.class);
        var service = new PlacementPlanService(plans, placements, null, null, null, null, json);
        var old = plan(28, 622, "SUPERSEDED", 1);
        var newer = plan(29, 623, "APPROVED", 2);
        when(plans.findByVoyageId(125L)).thenReturn(List.of(old, newer));
        when(plans.findById(28L)).thenReturn(Optional.of(old));
        when(plans.findById(29L)).thenReturn(Optional.of(newer));
        var oldPosition = position(28);
        var newPosition = position(29);
        when(placements.findByPlacementPlanId(28L)).thenReturn(List.of(oldPosition));
        when(placements.findByPlacementPlanId(29L)).thenReturn(List.of(newPosition));
        when(json.view(old)).thenReturn(mapper.readTree("""
            {"validationResult":{"valid":true,"routeProof":{"planId":28,"planRevision":1,
            "events":[{"stopId":623,"reservationVehicleId":1878,"action":"UNLOAD",
            "verified":true,"xMm":3990,"yMm":33530,"rotationDeg":0}]}}}
            """));
        when(json.view(newer)).thenReturn(mapper.readTree("""
            {"validationResult":{"valid":true,"routeProof":{"planId":29,"planRevision":1,"events":[]}}}
            """));
        var actual = mapper.readTree(""" 
            {"deckId":1,"xMm":3990,"yMm":33530,"rotationDeg":0}
            """);
        var source = service.approvedUnloadSource(125, List.of(622L, 623L), 623, 1878, actual).orElseThrow();
        assertEquals(28L, source.position().getPlacementPlanId());
        assertTrue(service.approvedUnloadSource(125, List.of(622L, 623L), 624, 1878, actual).isEmpty());
        assertTrue(service.approvedUnloadSource(125, List.of(622L, 623L), 623, 1878,
            mapper.readTree("{\"deckId\":1,\"xMm\":3991,\"yMm\":33530,\"rotationDeg\":0}")).isEmpty());
    }

    private PlacementPlan plan(long id, long stop, String status, int day) {
        var p = mock(PlacementPlan.class);
        when(p.getId()).thenReturn(id);
        when(p.getVoyageStopId()).thenReturn(stop);
        when(p.getStatus()).thenReturn(status);
        when(p.getApprovedAt()).thenReturn(Instant.parse("2026-12-0" + day + "T00:00:00Z"));
        when(p.getRevision()).thenReturn(1);
        return p;
    }

    private VehiclePlacement position(long plan) {
        var p = mock(VehiclePlacement.class);
        when(p.getPlacementPlanId()).thenReturn(plan);
        when(p.getReservationVehicleId()).thenReturn(1878L);
        when(p.getVesselDeckId()).thenReturn(1L);
        when(p.getXMm()).thenReturn(BigDecimal.valueOf(3990));
        when(p.getYMm()).thenReturn(BigDecimal.valueOf(33530));
        return p;
    }
}
