package com.project.rampway.reservations.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.entity.VoyageStop;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

// 조회 권한을 확인한 예약만 목록 또는 상세 응답으로 변환한다.
@Service
@Transactional(readOnly = true)
public class ReservationQueryService {
    private final com.project.rampway.members.admin.service.AdminScopeService adminScopes;
    private final ReservationRepository reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final ObjectMapper objectMapper;

    // 예약과 탑승 명단, 결제·환불 이력에 필요한 저장소를 생성자로 받는다.
    public ReservationQueryService(ReservationRepository reservations, PassengerRepository passengers,
                                   ReservationVehicleRepository vehicles, PaymentRepository payments,
                                   RefundRepository refunds, ObjectMapper objectMapper,
                                   com.project.rampway.members.admin.service.AdminScopeService adminScopes) {
        this.adminScopes = adminScopes;
        this.reservations = reservations;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.payments = payments;
        this.refunds = refunds;
        this.objectMapper = objectMapper;
    }

    // 로그인한 회원 ID로만 예약을 검색하고 최신 예약부터 10건씩 조회한다.
    public PageResponse<ReservationDtos.Summary> list(SessionPrincipal actor, Integer pageNumber) {
        Long memberId = requireMember(actor);
        Page<Reservation> page = reservations.findByMemberIdOrderByCreatedAtDescIdDesc(
                memberId, ListPaging.request(pageNumber));
        FinancialHistory history = loadHistory(page.getContent().stream().map(this::paymentReservationId).distinct().toList());
        return PageResponse.from(page.map(reservation -> new ReservationDtos.Summary(
                reservation.getId(), reservation.getReservationNumber(), reservation.getVoyageId(),
                stop(reservation.getBoardingStopIdReference(), true),
                stop(reservation.getAlightingStopIdReference(), false),
                reservation.getTotalAmount(), ReservationDtos.ReservationStatus.valueOf(reservation.getStatus()),
                paymentStatus(history.paymentsFor(paymentReservationId(reservation))),
                refundStatus(history.refundsFor(paymentReservationId(reservation))))));
    }

    // 회원은 예약 ID와 회원 ID가 모두 일치하는 경우에만 상세를 볼 수 있다.
    public ReservationDtos.Detail detail(SessionPrincipal actor, Long id) {
        return toDetail(findAuthorized(actor, id, false));
    }

    // 주문번호로 결제와 묶인 예약을 찾되, 결제에 연결된 대표 예약의 조회 권한부터 확인한다.
    public ReservationDtos.OrderReservations order(SessionPrincipal actor, String orderNumber) {
        Payment payment = payments.findByOrderNumber(orderNumber).orElseThrow(ReservationQueryService::notFound);
        Reservation root = findAuthorized(actor, payment.getReservationId(), false);
        var legs = returnLeg(root, false)
                .map(inbound -> List.of(toDetail(root), toDetail(inbound)))
                .orElseGet(() -> List.of(toDetail(root)));
        return new ReservationDtos.OrderReservations(orderNumber, ReservationPaymentService.toDetail(payment), legs);
    }

    // 대표 예약을 잠근 경우에만 오는 편을 추가로 잠근다. 두 편은 반드시 같은 예약자 소유여야 한다.
    Optional<Reservation> returnLeg(Reservation root, boolean forUpdate) {
        return (forUpdate ? reservations.findForUpdateByRoundTripRootId(root.getId())
                : reservations.findByRoundTripRootId(root.getId())).map(inbound -> {
            if (!Objects.equals(root.getMemberId(), inbound.getMemberId())
                    || !Objects.equals(root.getBookerType(), inbound.getBookerType())
                    || !Objects.equals(root.getBookerEmail(), inbound.getBookerEmail())) {
                throw notFound();
            }
            return inbound;
        });
    }

    // 통합 결제는 가는 편에 기록하므로 오는 편 상세도 해당 결제 상태를 사용한다.
    private Long paymentReservationId(Reservation reservation) {
        return reservation.getRoundTripRootId() == null ? reservation.getId() : reservation.getRoundTripRootId();
    }

    // 왕복 주문에 편도 취소·환불을 적용하면 한 편만 취소될 수 있으므로 별도 계약이 준비될 때까지 제한한다.
    void requireSingleLegModification(Reservation reservation) {
        if (reservation.getRoundTripRootId() != null || returnLeg(reservation, false).isPresent()) {
            throw new ApiException(ErrorCode.ROUND_TRIP_CHANGE_UNAVAILABLE);
        }
    }

    // 예약 상세와 동일한 권한을 확인한 뒤 해당 예약의 여객만 ID 순으로 10명씩 조회한다.
    public PageResponse<ReservationDtos.Passenger> listPassengers(SessionPrincipal actor, Long reservationId, Integer page) {
        findAuthorized(actor, reservationId, false);
        return PageResponse.from(passengers.findByReservationIdOrderByIdAsc(reservationId, ListPaging.request(page))
                .map(passenger -> new ReservationDtos.Passenger(passenger.getId(), passenger.getName(),
                        passenger.getBirthDate(), passenger.getPassengerType(), passenger.getStatus())));
    }

    // 예약 권한을 확인한 뒤 해당 예약의 차량만 ID 순으로 10대씩 조회한다.
    public PageResponse<ReservationDtos.Vehicle> listVehicles(SessionPrincipal actor, Long reservationId, Integer page) {
        findAuthorized(actor, reservationId, false);
        // 계근값이 있으면 실측 중량을, 계근 전에는 예약 당시 예상 중량을 내려준다.
        return PageResponse.from(vehicles.findByReservationIdOrderByIdAsc(reservationId, ListPaging.request(page))
                .map(vehicle -> new ReservationDtos.Vehicle(vehicle.getId(), vehicle.getPlateNumber(),
                        vehicle.getVehicleType(), vehicle.getStatus(), vehicle.getDriverPassengerId(),
                        vehicle.weightForCapacityKg())));
    }

    // 조회와 취소에서 같은 소유권 규칙을 적용하고, 변경할 때만 예약 행을 잠근다.
    // 내부 스케줄러 전용이며 HTTP 요청 처리에서는 소유권 확인 메서드를 사용한다.
    Reservation lockForPaymentReconciliation(Long id) {
        return reservations.lockById(id).orElseThrow(() ->
                new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
    }

    // 결제 업무 전용: 관리자 접수 예약과 현재 배정을 확인한다. 일반 예약 조회 권한은 넓히지 않는다.
    Reservation findForPayment(SessionPrincipal actor, Long id, boolean lock) {
        if (actor != null && java.util.Set.of(Role.ADMIN, Role.SUPER_ADMIN, Role.FIELD_MANAGER, Role.VESSEL_MANAGER).contains(actor.role())) {
            var row = reservations.findByIdForUpdate(id).filter(r -> "ONSITE".equals(r.getBookingChannel()))
                    .orElseThrow(ReservationQueryService::notFound);
            adminScopes.requireBookingStop(actor.memberId(), row.getBoardingStopId());
            return row;
        }
        return findAuthorized(actor,id,lock);
    }

    Reservation findAuthorized(SessionPrincipal actor, Long id, boolean forUpdate) {
        if (actor != null && actor.role() == Role.GUEST) {
            return findGuestReservation(actor, id, forUpdate);
        }
        Long memberId = requireMember(actor);
        return (forUpdate ? reservations.findForUpdateByIdAndMemberId(id, memberId)
                : reservations.findByIdAndMemberId(id, memberId)).orElseThrow(ReservationQueryService::notFound);
    }

    // 공개 조회에는 예매번호만 받고 일정과 상태만 반환한다.
    public ReservationDtos.GuestLookup lookupGuest(String number) {
        // 공개 조회에는 예측하기 어려운 신규 형식만 허용하고, 탑승객·결제 정보는 반환하지 않는다.
        if (!number.matches("RW-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")) {
            throw notFound();
        }
        Reservation row = reservations.findByReservationNumberAndBookerType(number, "GUEST").orElseThrow(ReservationQueryService::notFound);
        return new ReservationDtos.GuestLookup(row.getReservationNumber(),
                ReservationDtos.ReservationStatus.valueOf(row.getStatus()), stop(row.getBoardingStopIdReference(), true),
                stop(row.getAlightingStopIdReference(), false));
    }

    public ReservationDtos.Detail guestDetail(SessionPrincipal actor) {
        if (actor == null) {
            throw ApiException.unauthorized();
        }
        return toDetail(findGuestReservation(actor, actor.reservationId(), false));
    }

    // 비회원 관리 세션의 예약 ID와 인증 이메일이 DB에 저장된 비회원 예약과 일치해야 한다.
    private Reservation findGuestReservation(SessionPrincipal actor, Long id, boolean forUpdate) {
        if (!actor.canManage(id) || actor.email() == null || actor.email().isBlank()) {
            throw ApiException.forbidden();
        }
        return (forUpdate ? reservations.findForUpdateByIdAndBookerEmailAndBookerType(id, actor.email(), "GUEST")
                : reservations.findByIdAndBookerEmailAndBookerType(id, actor.email(), "GUEST"))
                .orElseThrow(ReservationQueryService::notFound);
    }

    // 회원 ID는 요청 파라미터 대신 검증된 인증 정보에서 가져온다.
    private Long requireMember(SessionPrincipal actor) {
        if (actor == null) {
            throw ApiException.unauthorized();
        }
        if (actor.role() != Role.USER || actor.memberId() == null) {
            throw ApiException.forbidden();
        }
        return actor.memberId();
    }

    // 조회 범위에 들어오지 않는 예약은 동일한 404로 처리한다.
    private static ApiException notFound() {
        return new ApiException(ErrorCode.RESERVATION_NOT_FOUND);
    }

    // 현재 페이지의 예약에 관련된 결제와 환불만 각각 한 번씩 조회하고 예약 ID별로 묶는다.
    private FinancialHistory loadHistory(List<Long> reservationIds) {
        if (reservationIds.isEmpty()) {
            return new FinancialHistory(Map.of(), Map.of());
        }
        List<Payment> paymentRows = payments.findByReservationIdInOrderByRequestedAtDescIdDesc(reservationIds);
        if (paymentRows.isEmpty()) {
            return new FinancialHistory(Map.of(), Map.of());
        }
        Map<Long, Payment> paymentById = paymentRows.stream()
                .collect(Collectors.toMap(Payment::getId, Function.identity()));
        return new FinancialHistory(
                paymentRows.stream().collect(Collectors.groupingBy(Payment::getReservationId)),
                refunds.findByPaymentIdInOrderByRequestedAtDescIdDesc(paymentById.keySet()).stream()
                        .collect(Collectors.groupingBy(refund -> paymentById.get(refund.getPaymentId()).getReservationId())));
    }

    // 상세에서는 세 가지 상태와 결제·환불 이력, 예매 당시 확정한 운임을 함께 반환한다.
    ReservationDtos.Detail toDetail(Reservation reservation) {
        Long id = reservation.getId();
        Long paymentReservationId = paymentReservationId(reservation);
        FinancialHistory history = loadHistory(List.of(paymentReservationId));
        List<Payment> paymentRows = history.paymentsFor(paymentReservationId);
        List<Refund> refundRows = history.refundsFor(paymentReservationId);
        return new ReservationDtos.Detail(id, reservation.getReservationNumber(), reservation.getVoyageId(),
                reservation.getBoardingStopId(), reservation.getAlightingStopId(),
                ReservationDtos.ReservationStatus.valueOf(reservation.getStatus()), reservation.getTotalAmount(),
                ReservationDtos.BookingChannel.valueOf(reservation.getBookingChannel()),
                paymentStatus(paymentRows), refundStatus(refundRows),
                paymentRows.stream().map(ReservationPaymentService::toDetail).toList(),
                refundRows.stream().map(ReservationRefundService::toDetail).toList(),
                stop(reservation.getBoardingStopIdReference(), true),
                stop(reservation.getAlightingStopIdReference(), false),
                reservation.getFareSnapshot() == null ? null : objectMapper.readTree(reservation.getFareSnapshot().toString()),
                reservation.getRoundTripRootId(), reservation.getResidentVerifiedAt(), reservation.getExpiresAt(),
                reservation.getConfirmedAt(), reservation.getCancelledAt(), reservation.getCreatedAt());
    }

    // 승선지는 출항 예정 시각, 하선지는 도착 예정 시각을 표시한다.
    private ReservationDtos.StopSummary stop(VoyageStop stop, boolean boarding) {
        var port = stop.getPortIdReference();
        return new ReservationDtos.StopSummary(stop.getId(), stop.getPortId(), port.getPortCode(), port.getName(),
                boarding ? stop.getScheduledDepartureAt() : stop.getScheduledArrivalAt());
    }

    // 최초 운임의 결제 완료 이력이 있으면 우선한다. 아직 결제 전이면 가장 최근 최초 결제 시도를 표시한다.
    private PaymentDtos.PaymentStatus paymentStatus(List<Payment> rows) {
        PaymentDtos.PaymentStatus latest = null;
        for (Payment payment : rows) {
            if (!"INITIAL".equals(payment.getPurpose())) {
                continue;
            }
            PaymentDtos.PaymentStatus status = PaymentDtos.PaymentStatus.valueOf(payment.getStatus());
            if (status == PaymentDtos.PaymentStatus.PAID || status == PaymentDtos.PaymentStatus.PARTIALLY_REFUNDED
                    || status == PaymentDtos.PaymentStatus.REFUNDED) {
                return status;
            }
            if (latest == null) {
                latest = status;
            }
        }
        return latest;
    }

    // 환불 내역은 최신순이므로 첫 번째 행에서 대표 환불 상태를 가져온다.
    private PaymentDtos.RefundStatus refundStatus(List<Refund> rows) {
        return rows.isEmpty() ? null : PaymentDtos.RefundStatus.valueOf(rows.getFirst().getStatus());
    }

    // 결제나 환불 이력이 없는 예약은 응답에서 빈 배열을 사용한다.
    private record FinancialHistory(Map<Long, List<Payment>> paymentRows, Map<Long, List<Refund>> refundRows) {
        List<Payment> paymentsFor(Long id) {
            return paymentRows.getOrDefault(id, List.of());
        }

        List<Refund> refundsFor(Long id) {
            return refundRows.getOrDefault(id, List.of());
        }
    }
}
