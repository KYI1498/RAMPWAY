package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.fares.entity.Fare;
import com.project.rampway.fares.repository.FareRepository;
import com.project.rampway.reservations.dto.ReservationDtos.QuoteRequest;
import com.project.rampway.reservations.dto.ReservationDtos.QuoteTrip;
import com.project.rampway.reservations.dto.ReservationDtos.QuoteVehicle;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 운임 방향, 차량 분류의 출처, 미지원 운임 처리 방식을 검증한다.
class ReservationQuoteServiceTest {
    private final VoyageRepository voyages = mock(VoyageRepository.class);
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final VehicleModelRepository models = mock(VehicleModelRepository.class);
    private final FareRepository fares = mock(FareRepository.class);
    private final ReservationQuoteService service = new ReservationQuoteService(voyages, stops, models, fares, mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));

    @Test
    void pricesBothDirectionsWithServerModelAndKeepsZeroFare() {
        // 두 편에 서로 다른 운임을 등록하고 소아 0원도 유효한 운임으로 집계한다.
        var outbound = trip(1L, 11L, 12L, 100L, 200L);
        var inbound = trip(2L, 21L, 22L, 200L, 100L);
        var model = mock(VehicleModel.class);
        when(model.getVehicleType()).thenReturn("SUV");
        when(models.findById(9L)).thenReturn(Optional.of(model));
        var outboundFares = List.of(
                fare("PASSENGER", "ADULT", 10000), fare("PASSENGER", "CHILD", 0), fare("VEHICLE", "SUV", 25000));
        var inboundFares = List.of(
                fare("PASSENGER", "ADULT", 8000), fare("PASSENGER", "CHILD", 0), fare("VEHICLE", "SUV", 22000));
        when(fares.findByDeparturePortIdAndArrivalPortIdAndStatus(100L, 200L, "ACTIVE")).thenReturn(outboundFares);
        when(fares.findByDeparturePortIdAndArrivalPortIdAndStatus(200L, 100L, "ACTIVE")).thenReturn(inboundFares);

        var quote = service.quote(new QuoteRequest(List.of(outbound, inbound), List.of(0, 3),
                List.of(new QuoteVehicle("표시용 이름", 1, 0, 9L, "TRUCK"))));

        assertEquals(18000, quote.passengers());
        assertEquals(47000, quote.vehicles());
        assertEquals(65000, quote.total());
        assertEquals(List.of(22000L), quote.legs().getLast().vehicleAmounts());
    }

    @Test
    void keepsUnsupportedPolicySeparateFromMissingFare() {
        var trip = trip(1L, 11L, 12L, 100L, 200L);
        var unsupported = assertThrows(ApiException.class,
                () -> service.quote(new QuoteRequest(List.of(trip), List.of(4), List.of())));
        var missing = assertThrows(ApiException.class,
                () -> service.quote(new QuoteRequest(List.of(trip), List.of(0), List.of())));

        assertEquals("FARE_POLICY_UNAVAILABLE", unsupported.getCode());
        assertEquals("FARE_NOT_AVAILABLE", missing.getCode());
    }

    // 실제 항차에 속하는 승선·하선 기항지를 준비한다.
    private QuoteTrip trip(Long voyageId, Long boardingId, Long alightingId, Long from, Long to) {
        when(voyages.findById(voyageId)).thenReturn(Optional.of(mock(Voyage.class)));
        var boarding = stop(voyageId, from, 1);
        when(boarding.getBoardingAllowed()).thenReturn(true);
        when(stops.findById(boardingId)).thenReturn(Optional.of(boarding));
        var alighting = stop(voyageId, to, 2);
        when(alighting.getAlightingAllowed()).thenReturn(true);
        when(stops.findById(alightingId)).thenReturn(Optional.of(alighting));
        return new QuoteTrip(null, null, null, null, null, null, false, voyageId, boardingId, alightingId);
    }

    private VoyageStop stop(Long voyageId, Long portId, int order) {
        var stop = mock(VoyageStop.class);
        when(stop.getVoyageId()).thenReturn(voyageId);
        when(stop.getPortId()).thenReturn(portId);
        when(stop.getStopOrder()).thenReturn(order);
        return stop;
    }

    private Fare fare(String type, String category, long amount) {
        var fare = mock(Fare.class);
        when(fare.getFareType()).thenReturn(type);
        when(fare.getCategory()).thenReturn(category);
        when(fare.getAmount()).thenReturn(amount);
        return fare;
    }
}
