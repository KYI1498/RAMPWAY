package com.project.rampway.reservations.service;

import com.project.rampway.reservations.dto.ReservationDtos.LegSelection;
import com.project.rampway.reservations.service.LoadCapacityService.SegmentUsage;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityLimits;
import com.project.rampway.reservations.service.ReservationCapacityService.FailureReason;
import com.project.rampway.reservations.service.ReservationCapacityService.NewLoad;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 실제 기항 순서로 점유량을 조회하고 조회 결과를 수용량 계산에 넘기는지 검증한다.
class ReservationAvailabilityServiceTest {
    private final VoyageRepository voyages = mock(VoyageRepository.class);
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final LoadCapacityService loadCapacity = mock(LoadCapacityService.class);
    private final ReservationAvailabilityService service = new ReservationAvailabilityService(
            voyages, stops, loadCapacity, new ReservationCapacityService(), mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));
    private final LegSelection leg = new LegSelection(1L, 20L, 40L);
    private final NewLoad newLoad = new NewLoad(1, 1, BigDecimal.valueOf(75), BigDecimal.valueOf(900));
    private final CapacityLimits limits = new CapacityLimits(10, 5, BigDecimal.valueOf(4000), BigDecimal.valueOf(5000));

    @Test
    void reportsTheSecondSegmentWhenOnlyItExceedsTheVehicleWeightLimit() {
        // 중간 섬에서 승선하고 두 구간 중 두 번째에서만 차량 중량 한도를 넘긴다.
        configureLeg(Instant.MAX);
        when(loadCapacity.getSegmentUsages(1L, 2, 4)).thenReturn(List.of(
                segment(10L, 2, 1000), segment(11L, 3, 3500)));

        var result = service.check(leg, newLoad, limits, BigDecimal.ZERO);

        assertFalse(result.available());
        assertEquals(11L, result.failedSegmentId());
        assertEquals(FailureReason.VEHICLE_WEIGHT_LIMIT_EXCEEDED, result.reason());
    }

    @Test
    void stopsBeforeLoadingCapacityWhenTheBoardingDeadlineHasPassed() {
        // 승선 기항지의 마감이 지났다면 구간 점유량 조회를 하지 않는다.
        configureLeg(Instant.EPOCH);

        assertEquals(FailureReason.BOARDING_CLOSED, service.check(leg, newLoad, limits, BigDecimal.ZERO).reason());
        verifyNoInteractions(loadCapacity);
    }

    // DB ID와 기항 순서를 다르게 설정하여 순서 기준으로 계산하는지 확인한다.
    private void configureLeg(Instant deadline) {
        var voyage = mock(Voyage.class);
        when(voyage.getStatus()).thenReturn("SCHEDULED");
        when(voyages.findById(1L)).thenReturn(Optional.of(voyage));

        var boarding = mock(VoyageStop.class);
        when(boarding.getVoyageId()).thenReturn(1L);
        when(boarding.getStopOrder()).thenReturn(2);
        when(boarding.getBoardingAllowed()).thenReturn(true);
        when(boarding.getReservationDeadlineAt()).thenReturn(deadline);
        when(stops.findById(20L)).thenReturn(Optional.of(boarding));

        var alighting = mock(VoyageStop.class);
        when(alighting.getVoyageId()).thenReturn(1L);
        when(alighting.getStopOrder()).thenReturn(4);
        when(alighting.getAlightingAllowed()).thenReturn(true);
        when(stops.findById(40L)).thenReturn(Optional.of(alighting));
    }

    // 테스트에서는 기존 차량 중량만 다르게 설정한다.
    private SegmentUsage segment(Long id, int order, long vehicleWeight) {
        return new SegmentUsage(id, order, 20L, 40L, "OPEN", 0, 1, BigDecimal.ZERO,
                BigDecimal.valueOf(vehicleWeight));
    }
}
