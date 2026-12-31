package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.reservations.dto.ReservationDtos.LegSelection;
import com.project.rampway.reservations.service.LoadCapacityService.SegmentUsage;
import com.project.rampway.reservations.service.ReservationAvailabilityService.Inspection;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityCheck;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityLimits;
import com.project.rampway.reservations.service.ReservationCapacityService.NewLoad;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.repository.VoyageRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 고객 요청의 차량 모델과 인원수가 서버 설정 중량으로 변환되는지 확인한다.
class ReservationAvailabilityQueryServiceTest {
    private final VoyageRepository voyages = mock(VoyageRepository.class);
    private final VehicleModelRepository models = mock(VehicleModelRepository.class);
    private final ReservationAvailabilityService availability = mock(ReservationAvailabilityService.class);
    private final VesselLoadPolicyResolver loadPolicy = mock(VesselLoadPolicyResolver.class);

    // 신규 적재 없이 잔여량을 계산하고, 여러 구간 중 가장 제한적인 값을 반환한다.
    @Test
    void readsRemainingCapacityWithoutAddingNewLoad() {
        var vessel = voyageVessel();
        when(vessel.getMaxPassengers()).thenReturn(10);
        when(vessel.getMaxVehicles()).thenReturn(5);
        when(vessel.getMaxTotalLoadKg()).thenReturn(kg(5000));
        when(loadPolicy.combinedVehicleLimit(any())).thenReturn(kg(4000));
        var service = new ReservationAvailabilityQueryService(voyages, models,
                new ReservationLoadProperties(null, kg(100)), loadPolicy, availability, mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));
        var leg = new LegSelection(1L, 20L, 40L);
        var load = new NewLoad(0, 0, kg(0), kg(0));
        var limits = new CapacityLimits(10, 5, kg(4000), kg(5000));
        when(availability.inspect(leg, load, limits, kg(100))).thenReturn(new Inspection(
                new CapacityCheck(true, null, null),
                List.of(new SegmentUsage(11L, 2, 20L, 30L, "OPEN", 7, 1, kg(525), kg(1000)),
                        new SegmentUsage(12L, 3, 30L, 40L, "OPEN", 2, 4, kg(150), kg(3000)))));

        var result = service.getRemainingCapacity(1L, 20L, 40L);

        assertEquals(2, result.segments().size());
        assertEquals(3, result.remainingPassengers());
        assertEquals(1, result.remainingVehicles());
        assertEquals(kg(1000), result.remainingVehicleWeightKg());
        verifyNoInteractions(models);
    }

    @Test
    void calculatesNewLoadFromServerSettingsAndOnlyReturnsCapacityResult() {
        var vessel = voyageVessel();
        when(vessel.getMaxPassengers()).thenReturn(10);
        when(vessel.getMaxVehicles()).thenReturn(5);
        when(vessel.getMaxTotalLoadKg()).thenReturn(kg(5000));
        when(loadPolicy.combinedVehicleLimit(any())).thenReturn(kg(4000));
        var model = new com.project.rampway.vehicles.entity.VehicleModel();
        model.setMaxWeightKg(kg(900));
        when(models.findById(7L)).thenReturn(Optional.of(model));
        // 한도와 같으면 허용하고 한도가 1kg 낮아지면 같은 차량을 거절한다.
        when(vessel.getMaxVehicleWeightKg()).thenReturn(kg(900));
        var settings = new ReservationLoadProperties(kg(75), kg(100));
        var service = new ReservationAvailabilityQueryService(voyages, models, settings, loadPolicy, availability, mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));
        var leg = new LegSelection(1L, 20L, 40L);
        var load = new NewLoad(2, 1, kg(150), kg(900));
        var limits = new CapacityLimits(10, 5, kg(4000), kg(5000));
        when(availability.inspect(leg, load, limits, kg(100))).thenReturn(new Inspection(
                new CapacityCheck(true, null, null),
                List.of(new SegmentUsage(11L, 2, 20L, 40L, "OPEN", 3, 2, kg(225), kg(1500)))));

        var result = service.getAvailability(new AvailabilityRequest(1L, 20L, 40L, 2, 1, 7L));

        assertTrue(result.available());
        assertEquals(7, result.remainingPassengers());
        assertEquals(3, result.remainingVehicles());
        assertEquals(kg(2500), result.remainingVehicleWeightKg());
        assertNull(result.placementAvailable());
        verify(availability).inspect(leg, load, limits, kg(100));
        when(vessel.getMaxVehicleWeightKg()).thenReturn(kg(899));
        var overweight = service.getAvailability(new AvailabilityRequest(1L, 20L, 40L, 2, 1, 7L));
        assertFalse(overweight.available());
        assertEquals("SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED", overweight.failureReason());
    }

    @Test
    void reportsUnavailableConfigurationInsteadOfSoldOut() {
        voyageVessel();
        var service = new ReservationAvailabilityQueryService(voyages, models,
                new ReservationLoadProperties(null, null), loadPolicy, availability, mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));
        var request = new AvailabilityRequest(1L, 20L, 40L, 1, 0, null);

        var error = assertThrows(ApiException.class, () -> service.getAvailability(request));

        assertEquals(503, error.getStatus().value());
        assertEquals("CAPACITY_POLICY_UNAVAILABLE", error.getCode());
        verifyNoInteractions(availability);
    }

    // 테스트 항차에 설정 키가 4번인 선박을 배정한다.
    private Vessel voyageVessel() {
        var vessel = mock(Vessel.class);
        when(vessel.getId()).thenReturn(4L);
        var voyage = mock(Voyage.class);
        when(voyage.getVesselIdReference()).thenReturn(vessel);
        when(voyages.findById(1L)).thenReturn(Optional.of(voyage));
        return vessel;
    }

    private BigDecimal kg(long value) {
        return BigDecimal.valueOf(value);
    }
}
