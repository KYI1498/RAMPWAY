package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.dto.ReservationChangeDtos;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 기존 편도 예약과 운임을 보존하면서 추가 여객만 별도 차액 주문으로 처리한다.
@Service
public class ReservationChangeService {
    private static final String WAITING = "PENDING_PAYMENT";
    private final ReservationQueryService reservations;
    private final PaymentRepository payments;
    private final PassengerRepository passengers;
    private final VoyageSegmentRepository segments;
    private final ReservationAvailabilityQueryService availability;
    private final ReservationQuoteService quotes;
    private final ReservationLoadProperties loads;
    private final ReservationScheduleChangeService schedules;
    private final ReservationVehicleChangeService vehicleChanges;

    public ReservationChangeService(ReservationQueryService reservations, PaymentRepository payments,
            PassengerRepository passengers, VoyageSegmentRepository segments,
            ReservationAvailabilityQueryService availability, ReservationQuoteService quotes, ReservationLoadProperties loads, ReservationScheduleChangeService schedules, ReservationVehicleChangeService vehicleChanges) {
        this.reservations = reservations;
        this.payments = payments;
        this.passengers = passengers;
        this.segments = segments;
        this.availability = availability;
        this.quotes = quotes;
        this.loads = loads;
        this.schedules = schedules;
        this.vehicleChanges = vehicleChanges;
    }

    @Transactional
    public ReservationChangeDtos.Result request(SessionPrincipal actor, Long id, UUID changeId,
                                                  ReservationChangeDtos.Change request) {
        var reservation = reservations.findAuthorized(actor, id, true);
        reservations.requireSingleLegModification(reservation);
        var state = state(reservation);
        var history = state.withObject("/passengerAdditions");
        var names = JsonNodeFactory.instance.arrayNode();
        for (var person : request.additionalPassengers()) {
            names.addObject().put("name", person.name().strip()).put("birthDate", person.birthDate().toString())
                    .put("type", person.passengerType());
        }
        var previous = history.path(changeId.toString());
        if (!previous.isMissingNode()) {
            if (!previous.path("input").equals(names)) throw failure(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
            return result(reservation, previous);
        }
        JsonNode active = activeChange(reservation);
        if (holdsCapacity(reservation, active, payments, Instant.now())) throw failure(ErrorCode.RESERVATION_CHANGE_IN_PROGRESS);

        var deadline = deadline(reservation);
        var orders = payments.findByReservationIdOrderByRequestedAtDescIdDesc(id);
        if (orders.stream().noneMatch(order -> "INITIAL".equals(order.getPurpose()) && "PAID".equals(order.getStatus()))) {
            throw failure(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED);
        }
        int from = reservation.getBoardingStopOrder();
        int to = reservation.getAlightingStopOrder();
        if (segments.lockBookingSegments(reservation.getVoyageId(), from, to).size() != to - from) {
            throw failure(ErrorCode.RESERVATION_CAPACITY_CHANGED);
        }
        var seats = availability.getAvailability(new AvailabilityRequest(reservation.getVoyageId(),
                reservation.getBoardingStopId(), reservation.getAlightingStopId(), names.size(), 0, null));
        if (!seats.available()) throw failure(ErrorCode.RESERVATION_CAPACITY_CHANGED);
        var charges = quotes.pricePassengers(reservation.getBoardingStopIdReference().getPortId(),
                reservation.getAlightingStopIdReference().getPortId(),
                request.additionalPassengers().stream().map(person -> person.passengerType()).toList());
        deadline = earlier(deadline, deadline(reservation));
        Instant expires = earlier(deadline, Instant.now().plus(Duration.ofMinutes(15)));
        long extra = charges.stream().map(ReservationQuoteService.PassengerCharge::amount).reduce(0L, Math::addExact);
        var draft = history.putObject(changeId.toString());
        draft.put("id", changeId.toString()).put("status", WAITING).put("expiresAt", expires.toString())
                .put("previousAmount", reservation.getTotalAmount()).put("additionalAmount", extra)
                .put("newAmount", Math.addExact(reservation.getTotalAmount(), extra))
                .put("unitWeightKg", loads.passengerWeightKg());
        draft.set("input", names);
        var lines = draft.putArray("charges");
        for (var charge : charges) {
            lines.addObject().put("fareId", charge.fareId()).put("category", charge.category()).put("amount", charge.amount());
        }
        state.put("activePassengerAddition", changeId.toString());
        reservation.recordChanges(state);
        if (extra == 0) apply(reservation, draft);
        return result(reservation, draft);
    }

    @Transactional
    public ReservationPaymentService.Started startPayment(SessionPrincipal actor, Long id, UUID changeId) {
        var reservation = reservations.findAuthorized(actor, id, true);
        var draft = change(reservation, changeId);
        var existing = payments.findByIdempotencyKey(key(id, changeId));
        if (existing.isPresent() && !"FAILED".equals(existing.get().getStatus())
                && !"CANCELLED".equals(existing.get().getStatus())) {
            var payment = existing.get();
            if (!"PENDING".equals(payment.getStatus()) || payment.getPaymentKey() != null || canStart(reservation, draft)) {
                return new ReservationPaymentService.Started(toOrder(reservation, payment), false);
            }
        }
        if (!canStart(reservation, draft) || existing.isPresent()) throw failure(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED);
        var payment = new Payment(reservation.getId(), "RW-ADD-" + UUID.randomUUID(),
                draft.path("additionalAmount").asLong(), key(id, changeId), Instant.now());
        return new ReservationPaymentService.Started(toOrder(reservation, payments.save(payment)), true);
    }

    // 승인 중에는 만료 후에도 좌석을 보존하고, 결제 실패가 확정되면 점유를 해제한다.
    static boolean holdsCapacity(Reservation reservation, JsonNode active, PaymentRepository payments, Instant now) {
        if (!WAITING.equals(active.path("status").asText())) return false;
        if (now.isBefore(Instant.parse(active.path("expiresAt").asText()))) return true;
        return payments.existsByIdempotencyKeyAndStatusAndPaymentKeyIsNotNull(
                key(reservation.getId(), UUID.fromString(active.path("id").asText())), "PENDING");
    }

    static JsonNode activeChange(Reservation reservation) {
        JsonNode state = reservation.getChangeDetails();
        return state == null ? JsonNodeFactory.instance.missingNode()
                : state.path("passengerAdditions").path(state.path("activePassengerAddition").asText());
    }

    // 기존 승인 API에서 주문과 현재 변경이 같은지 확인한다.
    boolean canConfirm(Reservation reservation, Payment payment) {
        var draft = activeChange(reservation);
        return WAITING.equals(draft.path("status").asText())
                && payment.getIdempotencyKey().equals(key(reservation.getId(), UUID.fromString(draft.path("id").asText())))
                && payment.getAmount().equals(draft.path("additionalAmount").asLong())
                && "CONFIRMED".equals(reservation.getStatus());
    }

    // 새 항차의 임시 점유가 승인 요청 직전에 만료되는 경합을 막기 위한 잠금 범위다.
    java.util.Optional<ChangeRoute> approvalDestination(Reservation reservation) {
        var draft = activeChange(reservation);
        if (!"SCHEDULE".equals(draft.path("kind").asText())) return java.util.Optional.empty();
        return java.util.Optional.of(new ChangeRoute(draft.path("input").path("voyageId").asLong(),
                draft.path("fromOrder").asInt(), draft.path("toOrder").asInt()));
    }

    // 왕복은 양쪽 목적 구간의 결제 대기 자리를 모두 잠근다.
    java.util.List<ChangeRoute> roundApprovalDestinations(Reservation reservation) {
        var draft = activeChange(reservation);
        var routes = new java.util.ArrayList<ChangeRoute>();
        if ("SCHEDULE_ROUND".equals(draft.path("kind").asText())) {
            for (var move : draft.path("moves")) routes.add(new ChangeRoute(move.path("voyageId").asLong(),
                    move.path("fromOrder").asInt(), move.path("toOrder").asInt()));
        }
        return routes;
    }

    boolean isRoundSchedule(Reservation reservation) {
        return "SCHEDULE_ROUND".equals(activeChange(reservation).path("kind").asText());
    }

    record ChangeRoute(Long voyageId, int from, int to) {}

    boolean canStartApproval(Reservation reservation) {
        return canStart(reservation, activeChange(reservation));
    }

    void finish(Reservation reservation, boolean approved) {
        var state = state(reservation);
        var draft = (ObjectNode) state.path("passengerAdditions").path(state.path("activePassengerAddition").asText());
        reservation.recordChanges(state);
        if (!approved) {
            draft.put("status", "PAYMENT_FAILED");
            return;
        }
        // 차액 결제의 종류에 따라 기존 여객 추가 또는 확보된 새 항차를 반영한다.
        if ("SCHEDULE".equals(draft.path("kind").asText())) schedules.completePaidMove(reservation, draft);
        else if ("SCHEDULE_ROUND".equals(draft.path("kind").asText())) schedules.completePaidRoundMove(reservation, draft);
        else if ("VEHICLE".equals(draft.path("kind").asText())) vehicleChanges.completePaidReplacement(reservation, draft);
        else apply(reservation, draft);
    }

    private boolean canStart(Reservation reservation, JsonNode draft) {
        if (!"CONFIRMED".equals(reservation.getStatus()) || !WAITING.equals(draft.path("status").asText())
                || draft.path("additionalAmount").asLong() <= 0
                || !Instant.now().isBefore(Instant.parse(draft.path("expiresAt").asText()))) return false;
        // 왕복은 변경한 편의 기한 중 가장 이른 시각을 요청 생성 시 확정한다.
        if ("SCHEDULE_ROUND".equals(draft.path("kind").asText())) return true;
        try {
            deadline(reservation);
            return true;
        } catch (ApiException unavailable) {
            return false;
        }
    }

    private Instant deadline(Reservation reservation) {
        var boarding = reservation.getBoardingStopIdReference();
        var voyage = boarding.getVoyageIdReference();
        if (!"CONFIRMED".equals(reservation.getStatus()) || boarding.getActualDepartureAt() != null
                || !Boolean.TRUE.equals(boarding.getBoardingAllowed())
                || java.util.Set.of("CANCELLED", "COMPLETED", "DEPARTED").contains(boarding.getStatus())
                || java.util.Set.of("CANCELLED", "COMPLETED").contains(voyage.getStatus())) {
            throw failure(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED);
        }
        Instant limit = earlier(voyage.onlineBookingDeadline(), boarding.getReservationDeadlineAt());
        limit = earlier(limit, boarding.getScheduledDepartureAt());
        if (limit == null || !Instant.now().isBefore(limit)) throw failure(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED);
        return limit;
    }

    // 결제 승인 트랜잭션 안에서만 실제 명단과 예약 금액을 변경한다.
    private void apply(Reservation reservation, ObjectNode draft) {
        var snapshot = reservation.getFareSnapshot() instanceof ObjectNode existing
                ? existing.deepCopy() : JsonNodeFactory.instance.objectNode();
        var fareRows = snapshot.withArray("passengers");
        var rows = new ArrayList<Passenger>();
        for (int index = 0; index < draft.path("input").size(); index++) {
            var input = draft.path("input").get(index);
            var line = draft.path("charges").get(index);
            rows.add(new Passenger(reservation.getId(), line.path("fareId").asLong(), input.path("name").asText(),
                    LocalDate.parse(input.path("birthDate").asText()), line.path("category").asText(),
                    draft.path("unitWeightKg").decimalValue(), line.path("amount").asLong()));
            fareRows.add(line.deepCopy());
        }
        passengers.saveAll(rows);
        long amount = draft.path("newAmount").asLong();
        snapshot.put("totalAmount", amount);
        reservation.applyPassengerAddition(amount, snapshot);
        draft.put("status", "APPLIED");
    }

    private static String key(Long reservationId, UUID changeId) {
        return "change:" + reservationId + ":" + changeId;
    }

    private ObjectNode state(Reservation reservation) {
        return reservation.getChangeDetails() instanceof ObjectNode current
                ? current.deepCopy() : JsonNodeFactory.instance.objectNode();
    }

    private JsonNode change(Reservation reservation, UUID id) {
        var value = state(reservation).path("passengerAdditions").path(id.toString());
        if (value.isMissingNode()) throw new ApiException(ErrorCode.RESERVATION_CHANGE_NOT_FOUND);
        return value;
    }

    private ReservationChangeDtos.Result result(Reservation reservation, JsonNode draft) {
        String status = draft.path("status").asText();
        Instant expires = Instant.parse(draft.path("expiresAt").asText());
        if (WAITING.equals(status) && !holdsCapacity(reservation, draft, payments, Instant.now())) status = "EXPIRED";
        return new ReservationChangeDtos.Result(UUID.fromString(draft.path("id").asText()), reservation.getId(), status,
                draft.path("previousAmount").asLong(), draft.path("newAmount").asLong(), draft.path("additionalAmount").asLong(), expires);
    }

    private PaymentDtos.Order toOrder(Reservation reservation, Payment payment) {
        return new PaymentDtos.Order(payment.getId(), reservation.getId(), payment.getOrderNumber(),
                "RampWay " + reservation.getReservationNumber() + " 여객 추가", payment.getAmount(),
                PaymentDtos.PaymentStatus.valueOf(payment.getStatus()), PaymentDtos.Purpose.ADDITIONAL, payment.getRequestedAt());
    }

    private Instant earlier(Instant first, Instant second) {
        if (first == null) return second;
        return second == null || first.isBefore(second) ? first : second;
    }

    private ApiException failure(ErrorCode code) {
        return new ApiException(code, "현재 예약을 변경할 수 없습니다.");
    }
}
