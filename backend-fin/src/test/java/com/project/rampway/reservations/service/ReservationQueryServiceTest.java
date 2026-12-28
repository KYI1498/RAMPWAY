package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.List;
import java.math.BigDecimal;
import com.project.rampway.reservations.dto.ReservationDtos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

// 예약 조회가 인증된 회원이나 비회원의 범위를 벗어나지 않는지 확인한다.
class ReservationQueryServiceTest {
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final PassengerRepository passengers = mock(PassengerRepository.class);
    private final ReservationVehicleRepository vehicles = mock(ReservationVehicleRepository.class);
    private final ReservationQueryService service = new ReservationQueryService(
            reservations, passengers, vehicles, payments, mock(RefundRepository.class), new ObjectMapper(),
            mock(com.project.rampway.members.admin.service.AdminScopeService.class));

    // 인증된 주문은 가는 편과 오는 편을 반환하고 다른 주문의 관리 토큰은 거절한다.
    @Test
    void returnsBothLegsOnlyForTheAuthenticatedOrder() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);
        var other = new SessionPrincipal(null, 2L, Role.GUEST, "MANAGE", "guest@example.com", 44L);
        var root = orderLeg(42L, null);
        var inbound = orderLeg(43L, 42L);
        var payment = new Payment();
        payment.setId(10L);
        payment.setReservationId(42L);
        payment.setOrderNumber("RW-order");
        payment.setAmount(16000L);
        payment.setStatus("PAID");
        payment.setPurpose("INITIAL");
        when(payments.findByOrderNumber("RW-order")).thenReturn(Optional.of(payment));
        when(reservations.findByIdAndBookerEmailAndBookerType(42L, "guest@example.com", "GUEST"))
                .thenReturn(Optional.of(root));
        when(reservations.findByRoundTripRootId(42L)).thenReturn(Optional.of(inbound));
        when(payments.findByReservationIdInOrderByRequestedAtDescIdDesc(List.of(42L))).thenReturn(List.of(payment));

        var result = service.order(guest, "RW-order");

        assertEquals(List.of(42L, 43L), result.reservations().stream().map(ReservationDtos.Detail::id).toList());
        assertEquals(16000L, result.payment().amount());
        assertEquals(403, assertThrows(ApiException.class, () -> service.order(other, "RW-order")).getStatus().value());
    }

    private Reservation orderLeg(Long id, Long rootId) {
        var leg = mock(Reservation.class, RETURNS_DEEP_STUBS);
        when(leg.getId()).thenReturn(id);
        when(leg.getRoundTripRootId()).thenReturn(rootId);
        when(leg.getStatus()).thenReturn("CONFIRMED");
        when(leg.getBookingChannel()).thenReturn("ONLINE");
        when(leg.getTotalAmount()).thenReturn(8000L);
        when(leg.getFareSnapshot()).thenReturn(null);
        return leg;
    }

    // 비회원 관리 세션의 예약에 속한 차량을 10대 단위로 조회하고 기존 응답 필드를 채운다.
    @Test
    void pagesVehiclesForAuthorizedGuest() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);
        var reservation = mock(Reservation.class);
        var vehicle = mock(ReservationVehicle.class);
        var page = PageRequest.of(0, 10);
        when(reservations.findByIdAndBookerEmailAndBookerType(42L, "guest@example.com", "GUEST"))
                .thenReturn(Optional.of(reservation));
        when(vehicle.getId()).thenReturn(12L);
        when(vehicle.getPlateNumber()).thenReturn("12가3456");
        when(vehicle.getVehicleType()).thenReturn("PASSENGER_CAR");
        when(vehicle.getStatus()).thenReturn("RESERVED");
        when(vehicle.getDriverPassengerId()).thenReturn(3L);
        var weight = BigDecimal.valueOf(1500);
        when(vehicle.weightForCapacityKg()).thenReturn(weight);
        when(vehicles.findByReservationIdOrderByIdAsc(42L, page)).thenReturn(new PageImpl<>(List.of(vehicle), page, 1));

        var result = service.listVehicles(guest, 42L, null);

        assertEquals(0, result.page());
        assertEquals(10, result.size());
        assertEquals(List.of(new ReservationDtos.Vehicle(12L, "12가3456", "PASSENGER_CAR", "RESERVED", 3L, weight)),
                result.content());
    }

    // 회원 소유권이나 비회원 인증 범위를 통과하지 못하면 차량 행을 조회하지 않는다.
    @Test
    void blocksVehicleListOutsideReservationScope() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 43L);

        assertEquals(404, assertThrows(ApiException.class, () -> service.listVehicles(member, 42L, null)).getStatus().value());
        assertEquals(403, assertThrows(ApiException.class, () -> service.listVehicles(guest, 42L, null)).getStatus().value());
        verify(reservations).findByIdAndMemberId(42L, 7L);
        verifyNoInteractions(vehicles);
    }

    // 비회원 관리 세션이 연결된 예약만 조회하고 페이지 크기는 10으로 고정한다.
    @Test
    void pagesPassengersForAuthorizedGuest() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);
        var reservation = mock(Reservation.class);
        var page = PageRequest.of(1, 10);
        when(reservations.findByIdAndBookerEmailAndBookerType(42L, "guest@example.com", "GUEST"))
                .thenReturn(Optional.of(reservation));
        when(passengers.findByReservationIdOrderByIdAsc(42L, page)).thenReturn(Page.empty(page));

        var result = service.listPassengers(guest, 42L, 1);

        assertEquals(1, result.page());
        assertEquals(10, result.size());
    }

    // 다른 회원의 예약과 비회원 인증 범위 밖 예약의 명단은 저장소에서 조회하지 않는다.
    @Test
    void blocksPassengerListOutsideReservationScope() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 43L);

        assertEquals(404, assertThrows(ApiException.class, () -> service.listPassengers(member, 42L, null)).getStatus().value());
        assertEquals(403, assertThrows(ApiException.class, () -> service.listPassengers(guest, 42L, null)).getStatus().value());
        verify(reservations).findByIdAndMemberId(42L, 7L);
        verifyNoInteractions(passengers);
    }

    // 클라이언트가 페이지를 선택해도 조회 크기는 10건으로 고정된다.
    @Test
    void memberListUsesAuthenticatedIdAndTenRows() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var request = PageRequest.of(2, 10);
        when(reservations.findByMemberIdOrderByCreatedAtDescIdDesc(7L, request)).thenReturn(Page.empty(request));

        var result = service.list(member, 2);

        assertEquals(2, result.page());
        assertEquals(10, result.size());
        verifyNoInteractions(payments);
    }

    // 회원 상세 조회는 요청한 예약 ID와 인증된 회원 ID를 함께 검색한다.
    @Test
    void memberDetailReturnsNotFoundOutsideOwnership() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);

        assertEquals(404, assertThrows(ApiException.class, () -> service.detail(member, 42L)).getStatus().value());
        verify(reservations).findByIdAndMemberId(42L, 7L);
    }

    // 비회원 조회는 세션의 예약 ID와 이메일을 사용하고 다른 예약 요청은 검색 전에 거절한다.
    @Test
    void guestDetailUsesOnlyTheBoundReservation() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);

        assertEquals(403, assertThrows(ApiException.class, () -> service.detail(guest, 43L)).getStatus().value());
        assertEquals(403, assertThrows(ApiException.class, () -> service.list(guest, 0)).getStatus().value());
        verifyNoInteractions(reservations);

        assertEquals(404, assertThrows(ApiException.class, () -> service.guestDetail(guest)).getStatus().value());
        verify(reservations).findByIdAndBookerEmailAndBookerType(42L, "guest@example.com", "GUEST");
    }

    // 예약 생성용 비회원 세션으로 기존 예약을 조회할 수 없다.
    @Test
    void guestCreationSessionCannotReadReservations() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "CREATE", "guest@example.com", null);

        assertEquals(403, assertThrows(ApiException.class, () -> service.guestDetail(guest)).getStatus().value());
        verifyNoInteractions(reservations);
    }

    // 취소용 잠금 조회에서도 회원 소유권과 비회원 세션의 예약 범위를 적용한다.
    @Test
    void cancellationLockUsesTheSameOwnershipRules() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "MANAGE", "guest@example.com", 42L);

        assertEquals(403, assertThrows(ApiException.class, () -> service.findAuthorized(guest, 43L, true)).getStatus().value());
        verifyNoInteractions(reservations);
        assertEquals(404, assertThrows(ApiException.class, () -> service.findAuthorized(member, 42L, true)).getStatus().value());
        assertEquals(404, assertThrows(ApiException.class, () -> service.findAuthorized(guest, 42L, true)).getStatus().value());
        verify(reservations).findForUpdateByIdAndMemberId(42L, 7L);
        verify(reservations).findForUpdateByIdAndBookerEmailAndBookerType(42L, "guest@example.com", "GUEST");
    }
}
