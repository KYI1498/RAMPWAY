package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.dto.ReservationChangeDtos;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 변경 대기 상태에서는 기존 명단과 총액을 유지하고 중복 요청으로 좌석을 이중 확보하지 않는다.
class ReservationChangeServiceTest {
    // 왕복 차액은 대표 예약에 한 번만 주문을 생성하고 같은 변경 ID에 기존 주문을 돌려준다.
    @Test
    void guestReusesTheAdditionalOrderOnTheRootReservation() {
        var query = mock(ReservationQueryService.class);
        var payments = mock(PaymentRepository.class);
        var service = new ReservationChangeService(query, payments, mock(PassengerRepository.class),
                mock(VoyageSegmentRepository.class), mock(ReservationAvailabilityQueryService.class),
                mock(ReservationQuoteService.class), new ReservationLoadProperties(BigDecimal.valueOf(75), null),
                mock(ReservationScheduleChangeService.class), mock(ReservationVehicleChangeService.class));
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.test", 42L);
        var root = mock(Reservation.class);
        var changeId = UUID.randomUUID();
        var history = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        history.putObject("passengerAdditions").putObject(changeId.toString())
                .put("kind", "SCHEDULE_ROUND").put("status", "PENDING_PAYMENT")
                .put("additionalAmount", 5000).put("expiresAt", Instant.now().plusSeconds(900).toString());
        when(query.findAuthorized(guest, 42L, true)).thenReturn(root);
        when(root.getId()).thenReturn(42L);
        when(root.getStatus()).thenReturn("CONFIRMED");
        when(root.getChangeDetails()).thenReturn(history);
        var stored = new AtomicReference<Payment>();
        when(payments.findByIdempotencyKey("change:42:" + changeId))
                .thenAnswer(call -> java.util.Optional.ofNullable(stored.get()));
        when(payments.save(any(Payment.class))).thenAnswer(call -> {
            Payment payment = call.getArgument(0);
            payment.setId(88L);
            stored.set(payment);
            return payment;
        });

        var first = service.startPayment(guest, 42L, changeId);
        var retry = service.startPayment(guest, 42L, changeId);

        assertEquals(42L, first.order().reservationId());
        assertEquals(first.order().orderId(), retry.order().orderId());
        assertEquals(first.order().id(), retry.order().id());
        verify(payments).save(any(Payment.class));
    }

    @Test
    void holdsAdditionalPassengerUntilPayment() {
        var query = mock(ReservationQueryService.class);
        var payments = mock(PaymentRepository.class);
        var passengers = mock(PassengerRepository.class);
        var segments = mock(VoyageSegmentRepository.class);
        var availability = mock(ReservationAvailabilityQueryService.class);
        var quotes = mock(ReservationQuoteService.class);
        var service = new ReservationChangeService(query, payments, passengers, segments, availability, quotes,
                new ReservationLoadProperties(BigDecimal.valueOf(75), null), mock(ReservationScheduleChangeService.class), mock(ReservationVehicleChangeService.class));
        var actor = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var booking = mock(Reservation.class);
        var from = mock(VoyageStop.class);
        var to = mock(VoyageStop.class);
        var voyage = mock(Voyage.class);
        var changes = new AtomicReference<JsonNode>();
        when(query.findAuthorized(actor, 42L, true)).thenReturn(booking);
        when(booking.getId()).thenReturn(42L);
        when(booking.getStatus()).thenReturn("CONFIRMED");
        when(booking.getTotalAmount()).thenReturn(8000L);
        when(booking.getChangeDetails()).thenAnswer(call -> changes.get());
        doAnswer(call -> { changes.set(call.getArgument(0)); return null; }).when(booking).recordChanges(any());
        when(booking.getVoyageId()).thenReturn(2L);
        when(booking.getBoardingStopId()).thenReturn(4L);
        when(booking.getAlightingStopId()).thenReturn(5L);
        when(booking.getBoardingStopOrder()).thenReturn(1);
        when(booking.getAlightingStopOrder()).thenReturn(2);
        when(booking.getBoardingStopIdReference()).thenReturn(from);
        when(booking.getAlightingStopIdReference()).thenReturn(to);
        when(from.getVoyageIdReference()).thenReturn(voyage);
        when(from.getPortId()).thenReturn(6L);
        when(to.getPortId()).thenReturn(7L);
        when(from.getStatus()).thenReturn("SCHEDULED");
        when(voyage.getStatus()).thenReturn("SCHEDULED");
        when(from.getBoardingAllowed()).thenReturn(true);
        when(voyage.onlineBookingDeadline()).thenReturn(Instant.now().plusSeconds(1800));
        var initial = new Payment();
        initial.setPurpose("INITIAL");
        initial.setStatus("PAID");
        when(payments.findByReservationIdOrderByRequestedAtDescIdDesc(42L)).thenReturn(List.of(initial));
        when(segments.lockBookingSegments(2L, 1, 2)).thenReturn(List.of(mock(VoyageSegment.class)));
        var capacity = mock(VoyageDtos.Availability.class);
        when(capacity.available()).thenReturn(true);
        when(availability.getAvailability(any())).thenReturn(capacity);
        when(quotes.pricePassengers(6L, 7L, List.of(0)))
                .thenReturn(List.of(new ReservationQuoteService.PassengerCharge(15L, "ADULT", 8000L)));
        var input = new ReservationChangeDtos.Change(List.of(new ReservationDtos.PassengerInput(
                "테스트", LocalDate.of(1990, 1, 1), 0)));

        UUID id = UUID.randomUUID();
        var result = service.request(actor, 42L, id, input);
        assertEquals("PENDING_PAYMENT", result.status());
        assertEquals(16000L, result.newAmount());
        assertEquals(result, service.request(actor, 42L, id, input));
        assertEquals("RESERVATION_CHANGE_IN_PROGRESS",
                assertThrows(ApiException.class, () -> service.request(actor, 42L, UUID.randomUUID(), input)).getCode());
        assertTrue(ReservationChangeService.holdsCapacity(booking, ReservationChangeService.activeChange(booking),
                payments, Instant.now()));
        verifyNoInteractions(passengers);
        verify(booking, never()).applyPassengerAddition(anyLong(), any());
    }
}
