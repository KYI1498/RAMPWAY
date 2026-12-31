package com.project.rampway.reservations.service;

import com.project.rampway.reservations.dto.ReservationChangeDtos.PassengerReductionRequest;
import com.project.rampway.reservations.dto.ReservationChangeDtos.PassengerReductionResult;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 편도에서 여객을 줄이고, 원결제별 잔액 안에서 관리자 처리용 환불을 접수한다.
@Service
public class PassengerReductionService {
    private static final Set<String> REFUNDABLE = Set.of("PAID", "PARTIALLY_REFUNDED");
    private final ReservationQueryService reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final VoyageSegmentRepository segments;
    private final PaymentRepository payments;
    private final RefundRepository refunds;

    public PassengerReductionService(ReservationQueryService reservations, PassengerRepository passengers,
            ReservationVehicleRepository vehicles, VoyageSegmentRepository segments,
            PaymentRepository payments, RefundRepository refunds) {
        this.reservations = reservations;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.segments = segments;
        this.payments = payments;
        this.refunds = refunds;
    }

    @Transactional
    public PassengerReductionResult reduce(SessionPrincipal actor, Long id, UUID requestId, PassengerReductionRequest request) {
        var reservation = reservations.findAuthorized(actor, id, true);
        reservations.requireSingleLegModification(reservation);

        // 요청 키를 예약 행에 남겨 좌석을 두 번 해제하거나 환불을 다시 생성하지 않도록 한다.
        var ids = new HashSet<>(request.passengerIds());
        if (ids.size() != request.passengerIds().size()) throw unavailable();
        var history = reservation.getChangeDetails() instanceof ObjectNode node
                ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
        var reductions = history.withObject("/passengerReductions");
        var previous = reductions.path(requestId.toString());
        var input = JsonNodeFactory.instance.objectNode();
        var selected = input.putArray("passengerIds");
        ids.stream().sorted().forEach(selected::add);
        if (request.replacementDriverId() != null) input.put("driverId", request.replacementDriverId());
        if (!previous.isMissingNode()) {
            if (!previous.path("input").equals(input)) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT, "이미 다른 요청에 사용한 키입니다.");
            }
            return new PassengerReductionResult(previous.path("refundAmount").asLong(), previous.path("newTotalAmount").asLong());
        }

        Instant now = Instant.now();
        var boarding = reservation.getBoardingStopIdReference();
        if (!Set.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(reservation.getStatus())
                || boarding.getActualDepartureAt() != null || boarding.getScheduledDepartureAt() == null
                || Set.of("DEPARTED", "ARRIVED", "COMPLETED", "CANCELLED").contains(boarding.getStatus())
                || !now.isBefore(boarding.getScheduledDepartureAt())
                || ReservationChangeService.holdsCapacity(reservation, ReservationChangeService.activeChange(reservation), payments, now)) {
            throw unavailable();
        }
        var people = passengers.findByReservationIdOrderByIdAsc(id);
        // 승선이나 하선 처리가 시작된 명단은 고객 변경으로 다시 계산하지 않는다.
        if (people.stream().anyMatch(person -> !Set.of("RESERVED", "CANCELLED").contains(person.getStatus()))) {
            throw unavailable();
        }
        var removed = people.stream().filter(person -> ids.contains(person.getId())).toList();
        var kept = people.stream().filter(person -> !ids.contains(person.getId())
                && "RESERVED".equals(person.getStatus())).toList();
        if (removed.size() != ids.size() || removed.stream().anyMatch(person -> !"RESERVED".equals(person.getStatus()))
                || kept.isEmpty()) throw unavailable();

        int from = reservation.getBoardingStopOrder();
        int to = reservation.getAlightingStopOrder();
        // 결제 승인과 동일하게 예약 다음에 결제를 잠그고 구간을 잠근다.
        var orders = payments.findForUpdateByReservationIdOrderByIdAsc(id);
        if (orders.stream().anyMatch(order -> "PENDING".equals(order.getStatus()) && order.getPaymentKey() != null)
                || segments.lockBookingSegments(reservation.getVoyageId(), from, to).size() != to - from
                || !Instant.now().isBefore(boarding.getScheduledDepartureAt())) throw unavailable();

        var bookingVehicles = vehicles.findByReservationIdOrderByIdAsc(id);
        var affectedDrivers = bookingVehicles.stream().filter(vehicle -> !"CANCELLED".equals(vehicle.getStatus())
                && ids.contains(vehicle.getDriverPassengerId())).toList();
        // This request has one replacement driver; multiple drivers must be changed in separate requests.
        if (affectedDrivers.size() > 1 || (!affectedDrivers.isEmpty() && bookingVehicles.stream().anyMatch(vehicle ->
                !"CANCELLED".equals(vehicle.getStatus()) && !ids.contains(vehicle.getDriverPassengerId())
                        && java.util.Objects.equals(request.replacementDriverId(), vehicle.getDriverPassengerId())))) throw unavailable();
        for (var vehicle : bookingVehicles) {
            if (!"CANCELLED".equals(vehicle.getStatus()) && ids.contains(vehicle.getDriverPassengerId())) {
                if (!"RESERVED".equals(vehicle.getStatus())) throw unavailable();
                var replacement = kept.stream().filter(person -> person.getId().equals(request.replacementDriverId())
                        && "ADULT".equals(person.getPassengerType()))
                        .findFirst().orElseThrow(this::unavailable);
                vehicle.replaceDriver(replacement);
            }
        }

        // 취소 여객의 예약 당시 운임을 사용한다. 기존 정책과 동일하게 접수 수수료는 0원이다.
        long reduction = removed.stream().map(Passenger::getFareAmount).reduce(0L, Math::addExact);
        long newAmount = reservation.getTotalAmount() - reduction;
        if (newAmount < 0) throw unavailable();
        long unallocated = reduction;
        for (var payment : orders) {
            if (unallocated == 0) break;
            if (!REFUNDABLE.contains(payment.getStatus())) continue;
            var existing = refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(payment.getId());
            long alreadyAllocated = existing.stream().filter(refund -> Set.of("COMPLETED", "REQUESTED", "PROCESSING")
                    .contains(refund.getStatus())).map(Refund::getCancellationAmount).reduce(0L, Math::addExact);
            long amount = Math.min(unallocated, Math.max(0, payment.getAmount() - alreadyAllocated));
            if (amount == 0) continue;
            // 관리자는 요청에 기록된 이 금액만 토스에서 부분 취소한다.
            refunds.save(new Refund(payment.getId(), actor.memberId(), "passenger:" + id + ":" + requestId + ":" + payment.getId(),
                    amount, 0, "여객 감소", now));
            unallocated -= amount;
        }
        if (unallocated != 0) throw unavailable();

        removed.forEach(Passenger::cancelReservation);
        var snapshot = reservation.getFareSnapshot() instanceof ObjectNode node
                ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
        var lines = snapshot.putArray("passengers");
        kept.forEach(person -> lines.addObject().put("fareId", person.getFareId())
                .put("category", person.getPassengerType()).put("amount", person.getFareAmount()));
        snapshot.put("totalAmount", newAmount);
        reductions.putObject(requestId.toString()).put("refundAmount", reduction).put("newTotalAmount", newAmount)
                .put("appliedAt", now.toString()).set("input", input);
        reservation.reducePassengers(newAmount, snapshot, history);
        return new PassengerReductionResult(reduction, newAmount);
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED);
    }

}
