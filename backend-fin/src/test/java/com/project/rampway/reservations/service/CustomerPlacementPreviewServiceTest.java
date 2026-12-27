package com.project.rampway.reservations.service;

import com.project.rampway.reservations.dto.ReservationDtos;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.project.rampway.placement.admin.service.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class CustomerPlacementPreviewServiceTest {
    @Test
    void savesOnlyAPlacedCandidateWithTheCurrentFingerprint() {
        var json = JsonMapper.builder().build();
        var availability = mock(ReservationAvailabilityQueryService.class);
        var policy = mock(ReservationSpacePolicy.class);
        var reservations = mock(ReservationQueryService.class);
        var vehicles = mock(ReservationVehicleRepository.class);
        var passengers = mock(PassengerRepository.class);
        var models = mock(VehicleModelRepository.class);
        var stops = mock(VoyageStopRepository.class);
        var placement = mock(PlacementService.class);
        var engine = mock(PlacementEngineClient.class);
        var plans = mock(PlacementPlanService.class);
        var service = new CustomerPlacementPreviewService(availability, policy, reservations, vehicles,
                passengers, models, stops, placement, engine, plans, json);
        var actor = new SessionPrincipal(7L, null, com.project.rampway.security.Role.USER, null, null, null);
        var request = new ReservationDtos.PlacementPreviewRequest(1L, 2L, 3L, 4L, 1, "12가3456", null,
                "BOOKING", null, null, "fingerprint");
        var capacity = new VoyageDtos.Availability(1L, 2L, 3L, true, 10, 1, BigDecimal.TEN, null, List.of(), null, null);
        when(availability.getAvailability(any(), isNull())).thenReturn(capacity);
        when(policy.inspect(eq(actor), any(), eq(capacity), isNull())).thenReturn(
                new ReservationSpacePolicy.Context(List.of("GENERAL"), List.of(new com.project.rampway.reservations.dto.ReservationDtos.SegmentRevision(9L, 1)),
                        "fingerprint", null));
        var model = new VehicleModel(); model.setVehicleType("PASSENGER_CAR"); model.setLengthMm(5000); model.setWidthMm(1800);
        model.setHeightMm(1500); model.setMaxWeightKg(BigDecimal.TEN);
        when(models.findById(4L)).thenReturn(Optional.of(model));
        var stop = new VoyageStop(); stop.setStopOrder(2);
        when(stops.findById(3L)).thenReturn(Optional.of(stop));
        var snapshot = json.createObjectNode().put("vesselId", 5).put("currentStopOrder", 1);
        snapshot.putArray("vehicles");
        when(placement.previewSnapshot(1, 2)).thenReturn(snapshot);
        when(engine.request(eq("recommend"), any())).thenReturn(json.readTree(
                "{\"candidates\":[{\"placements\":[{\"reservationVehicleId\":1}]}]}"));
        var result = service.preview(actor, request);
        assertTrue(result.available());
        assertNotNull(result.previewId());
        verify(plans).insertPlan(eq(2L), eq(1L), eq(5L), isNull(), isNull(), isNull(), eq("VIRTUAL"), any(), eq(7L));
        verify(plans).saveValidation(anyLong(), any());
    }
}
