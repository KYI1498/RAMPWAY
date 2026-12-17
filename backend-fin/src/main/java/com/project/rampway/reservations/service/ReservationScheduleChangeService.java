package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.entity.Refund;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import com.project.rampway.reservations.dto.ReservationChangeDtos;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 차량이 없는 확정 편도를 같은 항로의 동일 운임 항차로 옮긴다.
@Service
public class ReservationScheduleChangeService {
    private final ReservationQueryService reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository vehicles;
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final ReservationAvailabilityQueryService availability;
    private final ReservationQuoteService fares;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final com.project.rampway.vehicles.repository.VehicleModelRepository models;
    private final ReservationSpacePolicy space;
    private final PlacementPreviewVerifier verifier;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final jakarta.persistence.EntityManager entities;

    public ReservationScheduleChangeService(ReservationQueryService reservations, PassengerRepository passengers,
            ReservationVehicleRepository vehicles, VoyageStopRepository stops, VoyageSegmentRepository segments,
            ReservationAvailabilityQueryService availability, ReservationQuoteService fares, PaymentRepository payments, RefundRepository refunds,
            com.project.rampway.vehicles.repository.VehicleModelRepository models, ReservationSpacePolicy space,
            PlacementPreviewVerifier verifier, org.springframework.jdbc.core.JdbcTemplate jdbc, jakarta.persistence.EntityManager entities) {
        this.reservations = reservations;
        this.passengers = passengers;
        this.vehicles = vehicles;
        this.stops = stops;
        this.segments = segments;
        this.availability = availability;
        this.fares = fares;
        this.payments = payments;
        this.refunds = refunds;
        this.models = models;
        this.space = space;
        this.verifier = verifier;
        this.jdbc = jdbc;
        this.entities = entities;
    }

    @Transactional
    public Result move(SessionPrincipal actor, Long id, ReservationDtos.LegSelection destination) {
        var reservation = reservations.findAuthorized(actor, id, true);
        reservations.requireSingleLegModification(reservation);
        requireSettledPayment(id);
        return moveLocked(reservation, destination);
    }

    // 같은 왕복 주문에서 하나 또는 두 편의 새 일정을 하나의 트랜잭션으로 처리한다.
    @Transactional
    public RoundTripResult moveRoundTrip(SessionPrincipal actor, String orderNumber, RoundTripRequest request) {
        var payment = payments.findByOrderNumber(orderNumber).orElseThrow(this::unavailable);
        if (!"INITIAL".equals(payment.getPurpose()) || !"PAID".equals(payment.getStatus())) throw unavailable();
        var outbound = reservations.findAuthorized(actor, payment.getReservationId(), true);
        var inbound = reservations.returnLeg(outbound, true).orElseThrow(this::unavailable);
        if (!"CONFIRMED".equals(outbound.getStatus()) || !"CONFIRMED".equals(inbound.getStatus())
                || (request.outbound() == null && request.inbound() == null)) throw unavailable();
        requireSettledPayment(outbound.getId());
        if (ReservationChangeService.holdsCapacity(outbound, ReservationChangeService.activeChange(outbound),
                payments, Instant.now())) throw unavailable();

        var outboundEnd = request.outbound() == null ? outbound.getAlightingStopIdReference()
                : requireStop(request.outbound().voyageId(), request.outbound().alightingStopId());
        var inboundStart = request.inbound() == null ? inbound.getBoardingStopIdReference()
                : requireStop(request.inbound().voyageId(), request.inbound().boardingStopId());
        if (outboundEnd.getScheduledArrivalAt() == null || inboundStart.getScheduledDepartureAt() == null
                || !inboundStart.getScheduledDepartureAt().isAfter(outboundEnd.getScheduledArrivalAt())) throw unavailable();

        // 기존 및 신규 구간을 먼저 정렬해 잠근다. 두 편 중 하나가 실패하면 앞선 변경도 롤백된다.
        var routes = new java.util.ArrayList<Route>();
        routes.add(new Route(outbound.getVoyageId(), outbound.getBoardingStopOrder(), outbound.getAlightingStopOrder()));
        routes.add(new Route(inbound.getVoyageId(), inbound.getBoardingStopOrder(), inbound.getAlightingStopOrder()));
        addRoute(routes, request.outbound());
        addRoute(routes, request.inbound());
        routes.stream().sorted(Comparator.comparing(Route::voyageId).thenComparingInt(Route::from))
                .forEach(route -> segments.lockBookingSegments(route.voyageId(), route.from(), route.to()));
        var first = request.outbound() == null ? null : moveLocked(outbound, request.outbound());
        var second = request.inbound() == null ? null : moveLocked(inbound, request.inbound());
        return new RoundTripResult(first, second);
    }

    // 원결제 한 건을 기준으로 왕복 변경의 운임 차액을 합산한다.
    @Transactional
    public ReservationChangeDtos.Result requestPricedRoundTrip(SessionPrincipal actor, String orderNumber,
                                                                java.util.UUID key, PricedRoundTrip request) {
        var payment = payments.findByOrderNumber(orderNumber).orElseThrow(this::unavailable);
        if (!"INITIAL".equals(payment.getPurpose())) throw unavailable();
        var root = reservations.findAuthorized(actor, payment.getReservationId(), true);
        var inbound = reservations.returnLeg(root, true).orElseThrow(this::unavailable);
        var history = currentHistory(root);
        var entries = history.withObject("/passengerAdditions");
        var input = JsonNodeFactory.instance.objectNode();
        writeChoice(input, "outbound", request.outbound());
        writeChoice(input, "inbound", request.inbound());
        var prior = entries.path(key.toString());
        if (!prior.isMissingNode()) {
            if (!"SCHEDULE_ROUND".equals(prior.path("kind").asText()) || !sameScheduleInput(prior.path("input"), input))
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT);
            return toChangeResult(root, key, prior);
        }
        if (!"CONFIRMED".equals(root.getStatus()) || !"CONFIRMED".equals(inbound.getStatus())
                || input.isEmpty() || ReservationChangeService.holdsCapacity(root, ReservationChangeService.activeChange(root),
                        payments, Instant.now())) throw unavailable();
        requireSettledPayment(root.getId());

        // 두 편의 원래 구간과 새 구간을 정렬해 먼저 잠근다.
        var routes = new java.util.ArrayList<Route>();
        routes.add(new Route(root.getVoyageId(), root.getBoardingStopOrder(), root.getAlightingStopOrder()));
        routes.add(new Route(inbound.getVoyageId(), inbound.getBoardingStopOrder(), inbound.getAlightingStopOrder()));
        addRoute(routes, request.outbound() == null ? null : request.outbound().destination());
        addRoute(routes, request.inbound() == null ? null : request.inbound().destination());
        lockRoutes(routes);
        var first = prepareChoice(root, request.outbound(), actor);
        var second = prepareChoice(inbound, request.inbound(), actor);
        var firstEnd = first == null ? root.getAlightingStopIdReference() : first.to();
        var secondStart = second == null ? inbound.getBoardingStopIdReference() : second.from();
        if (firstEnd.getScheduledArrivalAt() == null || secondStart.getScheduledDepartureAt() == null
                || !secondStart.getScheduledDepartureAt().isAfter(firstEnd.getScheduledArrivalAt())
                || (first != null && second != null && overlaps(
                    new Route(first.from().getVoyageId(), first.from().getStopOrder(), first.to().getStopOrder()),
                    new Route(second.from().getVoyageId(), second.from().getStopOrder(), second.to().getStopOrder())))) throw unavailable();
        long oldAmount = Math.addExact(root.getTotalAmount(), inbound.getTotalAmount());
        long newAmount = Math.addExact(first == null ? root.getTotalAmount() : first.amount(),
                second == null ? inbound.getTotalAmount() : second.amount());
        long delta = Math.subtractExact(newAmount, oldAmount);

        // 원래 편과 목적 편의 마감보다 길게 홀드를 만들지 않는다.
        var expires = Instant.now().plusSeconds(900);
        var deadlines = new java.util.ArrayList<VoyageStop>();
        if (first != null) { deadlines.add(root.getBoardingStopIdReference()); deadlines.add(first.from()); }
        if (second != null) { deadlines.add(inbound.getBoardingStopIdReference()); deadlines.add(second.from()); }
        for (var stop : deadlines) {
            for (var limit : new Instant[]{stop.getScheduledDepartureAt(), stop.getReservationDeadlineAt(),
                    stop.getVoyageIdReference().onlineBookingDeadline()}) {
                if (limit != null && limit.isBefore(expires)) expires = limit;
            }
        }
        if (!expires.isAfter(Instant.now())) throw unavailable();
        var draft = entries.putObject(key.toString()).put("id", key.toString()).put("kind", "SCHEDULE_ROUND")
                .put("status", delta > 0 ? "PENDING_PAYMENT" : "APPLIED").put("expiresAt", expires.toString())
                .put("previousAmount", oldAmount).put("newAmount", newAmount)
                .put("additionalAmount", Math.max(0L, delta)).put("refundAmount", Math.max(0L, -delta));
        draft.set("input", input);
        var moves = draft.putArray("moves");
        writeMove(moves, root, first);
        writeMove(moves, inbound, second);
        history.put("activePassengerAddition", key.toString());
        root.recordChanges(history);
        if (delta <= 0) {
            if (delta < 0) requestRefund(actor, root.getId(), key, -delta);
            completePaidRoundMove(root, draft);
        }
        return toChangeResult(root, key, draft);
    }

    private void writeChoice(ObjectNode input, String name, PricedLeg choice) {
        if (choice == null) return;
        var leg = choice.destination();
        var node = input.putObject(name).put("voyageId", leg.voyageId())
                .put("boardingStopId", leg.boardingStopId()).put("alightingStopId", leg.alightingStopId());
        if (choice.previewId() != null) node.put("previewId", choice.previewId());
    }

    private PreparedMove prepareChoice(com.project.rampway.reservations.entity.Reservation reservation,
                                        PricedLeg choice, SessionPrincipal actor) {
        if (choice == null) return null;
        var result = prepareMove(reservation, choice.destination(), actor, choice.previewId());
        if (result == null) throw unavailable();
        return result;
    }

    private void writeMove(com.fasterxml.jackson.databind.node.ArrayNode moves,
            com.project.rampway.reservations.entity.Reservation leg, PreparedMove target) {
        if (target == null) return;
        var row = moves.addObject().put("reservationId", leg.getId())
                .put("sourceVoyageId", leg.getVoyageId()).put("sourceFrom", leg.getBoardingStopOrder())
                .put("sourceTo", leg.getAlightingStopOrder()).put("voyageId", target.from().getVoyageId())
                .put("boardingStopId", target.from().getId()).put("alightingStopId", target.to().getId())
                .put("fromOrder", target.from().getStopOrder()).put("toOrder", target.to().getStopOrder())
                .put("holdPassengers", target.people().size()).put("holdWeightKg", target.people().stream()
                    .map(Passenger::getEstimatedWeightKg).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
        var vehicle = target.snapshot().path("scheduleVehicle");
        if (!vehicle.isMissingNode()) row.put("holdVehicleWeightKg", vehicle.path("weightKg").decimalValue());
        row.set("targetFareSnapshot", target.snapshot());
    }

    // 승인 트랜잭션 안에서 두 편의 임시 확보를 실제 예약으로 바꾼다.
    void completePaidRoundMove(com.project.rampway.reservations.entity.Reservation root, ObjectNode draft) {
        var inbound = reservations.returnLeg(root, true).orElseThrow(this::unavailable);
        var routes = new java.util.ArrayList<Route>();
        for (var row : draft.path("moves")) {
            routes.add(new Route(row.path("sourceVoyageId").asLong(), row.path("sourceFrom").asInt(), row.path("sourceTo").asInt()));
            routes.add(new Route(row.path("voyageId").asLong(), row.path("fromOrder").asInt(), row.path("toOrder").asInt()));
        }
        lockRoutes(routes);
        draft.put("status", "APPLIED");
        for (var row : draft.path("moves")) {
            var leg = root.getId().equals(row.path("reservationId").asLong()) ? root : inbound;
            if (!leg.getId().equals(row.path("reservationId").asLong())
                    || !leg.getVoyageId().equals(row.path("sourceVoyageId").asLong())) throw unavailable();
            long voyageId = row.path("voyageId").asLong();
            applyMove(leg, requireStop(voyageId, row.path("boardingStopId").asLong()),
                    requireStop(voyageId, row.path("alightingStopId").asLong()),
                    (ObjectNode) row.path("targetFareSnapshot"), leg == root ? (ObjectNode) root.getChangeDetails() : currentHistory(leg));
        }
    }

    private void lockRoutes(List<Route> routes) {
        routes.stream().sorted(Comparator.comparing(Route::voyageId).thenComparingInt(Route::from)).forEach(route -> {
            if (segments.lockBookingSegments(route.voyageId(), route.from(), route.to()).size() != route.to() - route.from())
                throw unavailable();
        });
    }

    private boolean overlaps(Route first, Route second) {
        return first.voyageId().equals(second.voyageId()) && first.from() < second.to() && second.from() < first.to();
    }

    public record PricedLeg(@jakarta.validation.Valid @jakarta.validation.constraints.NotNull ReservationDtos.LegSelection destination,
                            @jakarta.validation.constraints.Size(max = 128)
                            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]+") String previewId) {}
    public record PricedRoundTrip(@jakarta.validation.Valid PricedLeg outbound, @jakarta.validation.Valid PricedLeg inbound) {}

    private void addRoute(List<Route> routes, ReservationDtos.LegSelection choice) {
        if (choice == null) return;
        var from = requireStop(choice.voyageId(), choice.boardingStopId());
        var to = requireStop(choice.voyageId(), choice.alightingStopId());
        if (from.getStopOrder() >= to.getStopOrder()) throw unavailable();
        routes.add(new Route(choice.voyageId(), from.getStopOrder(), to.getStopOrder()));
    }

    private void requireSettledPayment(Long id) {
        // 기존 결제가 유효한 경우만 이동하며, 진행 중인 결제 주문은 원래 항차에서 먼저 정리한다.
        var orders = payments.findByReservationIdOrderByRequestedAtDescIdDesc(id);
        if (orders.stream().noneMatch(order -> "INITIAL".equals(order.getPurpose())
                    && java.util.Set.of("PAID", "PARTIALLY_REFUNDED").contains(order.getStatus()))
                || orders.stream().anyMatch(order -> "PENDING".equals(order.getStatus()) && order.getPaymentKey() != null)) throw unavailable();
    }

    private Result moveLocked(com.project.rampway.reservations.entity.Reservation reservation,
                              ReservationDtos.LegSelection destination) {
        var target = prepareMove(reservation, destination);
        if (target == null) return new Result(reservation.getId(), destination.voyageId(), "APPLIED");
        if (!Objects.equals(reservation.getTotalAmount(), target.amount())) {
            throw new ApiException(ErrorCode.RESERVATION_CHANGE_FARE_MISMATCH, "차액이 있는 항차 변경 요청으로 다시 진행해 주세요.");
        }
        applyMove(reservation, target.from(), target.to(), target.snapshot(), currentHistory(reservation));
        return new Result(reservation.getId(), destination.voyageId(), "APPLIED");
    }

    // 차액이 있는 여객 편도는 신규 구간을 확보한 뒤 기존 차액 결제 경로에 연결한다.
    @Transactional
    public ReservationChangeDtos.Result requestPricedMove(SessionPrincipal actor, Long id, java.util.UUID key,
                                                          ReservationDtos.LegSelection choice) {
        return requestPricedMove(actor, id, key, choice, null);
    }

    // 기존 예약에 묶인 모델과 여객 수로 Vue가 AI에 전달할 입력을 만든다.
    @Transactional(readOnly = true)
    public VehicleSchedulePreview previewVehicleSchedule(SessionPrincipal actor, Long id, ReservationDtos.LegSelection choice) {
        return previewVehicleSchedule(actor, reservations.findAuthorized(actor, id, false), choice);
    }

    // 비회원 토큰의 대상은 왕복 대표 예약이므로 주문 소유권을 먼저 확인한다.
    @Transactional(readOnly = true)
    public VehicleSchedulePreview previewRoundVehicleSchedule(SessionPrincipal actor, String orderNumber,
                                                               Long legId, ReservationDtos.LegSelection choice) {
        var payment = payments.findByOrderNumber(orderNumber).orElseThrow(this::unavailable);
        if (!"INITIAL".equals(payment.getPurpose())) throw unavailable();
        var root = reservations.findAuthorized(actor, payment.getReservationId(), false);
        var inbound = reservations.returnLeg(root, false).orElseThrow(this::unavailable);
        var leg = root.getId().equals(legId) ? root : inbound;
        if (!leg.getId().equals(legId)) throw unavailable();
        return previewVehicleSchedule(actor, leg, choice);
    }

    private VehicleSchedulePreview previewVehicleSchedule(SessionPrincipal actor,
            com.project.rampway.reservations.entity.Reservation reservation, ReservationDtos.LegSelection choice) {
        Long id = reservation.getId();
        var rows = vehicles.findByReservationIdOrderByIdAsc(id);
        if (!"CONFIRMED".equals(reservation.getStatus()) || rows.size() != 1
                || choice.voyageId().equals(reservation.getVoyageId())) throw unavailable();
        var from = requireStop(choice.voyageId(), choice.boardingStopId());
        var to = requireStop(choice.voyageId(), choice.alightingStopId());
        if (!Objects.equals(from.getPortId(), reservation.getBoardingStopIdReference().getPortId())
                || !Objects.equals(to.getPortId(), reservation.getAlightingStopIdReference().getPortId())) throw unavailable();
        var vehicle = rows.getFirst();
        Long modelId = requireMovableVehicleModel(reservation, vehicle);
        int count = passengers.findByReservationIdOrderByIdAsc(id).size();
        var request = new AvailabilityRequest(choice.voyageId(), from.getId(), to.getId(), count, 1,
                modelId, vehicle.getPlateNumber(), vehicle.getVehicleId());
        var result = availability.getAvailability(request);
        var policy = space.inspectForSchedule(actor, request, result);
        if (policy == null || policy.allowedSpacePools().isEmpty()) throw unavailable();
        return new VehicleSchedulePreview(modelId, new com.project.rampway.voyages.dto.VoyageDtos.PreviewContext(
                policy.allowedSpacePools(), policy.segmentRevisions(), policy.inputFingerprint()));
    }

    public record VehicleSchedulePreview(Long vehicleModelId,
            com.project.rampway.voyages.dto.VoyageDtos.PreviewContext previewContext) {}

    // 차량 동반 일정 변경은 Vue가 전달한 공통 DB 판정까지 함께 확인한다.
    @Transactional
    public ReservationChangeDtos.Result requestPricedMove(SessionPrincipal actor, Long id, java.util.UUID key,
                                                          ReservationDtos.LegSelection choice, String previewId) {
        var reservation = reservations.findAuthorized(actor, id, true);
        reservations.requireSingleLegModification(reservation);
        var history = currentHistory(reservation);
        var entries = history.withObject("/passengerAdditions");
        var input = JsonNodeFactory.instance.objectNode().put("voyageId", choice.voyageId())
                .put("boardingStopId", choice.boardingStopId()).put("alightingStopId", choice.alightingStopId());
        if (previewId != null) input.put("previewId", previewId);
        var previous = entries.path(key.toString());
        if (!previous.isMissingNode()) {
            if (!"SCHEDULE".equals(previous.path("kind").asText()) || !sameScheduleInput(previous.path("input"), input)) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_CONFLICT, "이미 다른 요청에 사용한 키입니다.");
            }
            return toChangeResult(reservation, key, previous);
        }
        requireSettledPayment(id);
        var target = prepareMove(reservation, choice, actor, previewId);
        if (target == null) throw unavailable();
        long before = reservation.getTotalAmount();
        long delta = Math.subtractExact(target.amount(), before);
        var expires = Instant.now().plusSeconds(900);
        // 차액 결제 기한은 새 항차와 기존 항차의 온라인 접수 및 출항 기한을 넘지 않는다.
        for (var stop : List.of(target.from(), reservation.getBoardingStopIdReference())) {
            var deadline = stop.getVoyageIdReference().onlineBookingDeadline();
            if (deadline != null && deadline.isBefore(expires)) expires = deadline;
            var stopDeadline = stop.getReservationDeadlineAt();
            if (stopDeadline != null && stopDeadline.isBefore(expires)) expires = stopDeadline;
            var departure = stop.getScheduledDepartureAt();
            if (departure == null) throw unavailable();
            if (departure.isBefore(expires)) expires = departure;
        }
        if (!Instant.now().isBefore(expires)) throw unavailable();

        var draft = entries.putObject(key.toString()).put("id", key.toString()).put("kind", "SCHEDULE")
                .put("status", delta > 0 ? "PENDING_PAYMENT" : "APPLIED").put("expiresAt", expires.toString())
                .put("previousAmount", before).put("newAmount", target.amount())
                .put("additionalAmount", Math.max(0L, delta)).put("refundAmount", Math.max(0L, -delta))
                .put("fromOrder", target.from().getStopOrder()).put("toOrder", target.to().getStopOrder())
                .put("holdPassengers", target.people().size()).put("holdWeightKg", target.people().stream()
                        .map(Passenger::getEstimatedWeightKg).reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add));
        // 새 항차는 변경 확정 전에도 여객과 차량 중량을 함께 확보한다.
        var vehicle = target.snapshot().path("scheduleVehicle");
        if (!vehicle.isMissingNode()) draft.put("holdVehicleWeightKg", vehicle.path("weightKg").decimalValue());
        draft.set("input", input);
        draft.set("targetFareSnapshot", target.snapshot());
        history.put("activePassengerAddition", key.toString());
        if (delta > 0) {
            reservation.recordChanges(history);
        } else {
            if (delta < 0) requestRefund(actor, id, key, -delta);
            applyMove(reservation, target.from(), target.to(), target.snapshot(), history);
        }
        return toChangeResult(reservation, key, draft);
    }

    // 승인 응답을 반영할 때 이미 확보한 구간으로 이동하고 명단과 운임을 함께 갱신한다.
    void completePaidMove(com.project.rampway.reservations.entity.Reservation reservation, ObjectNode draft) {
        var input = draft.path("input");
        long voyageId = input.path("voyageId").asLong();
        var from = requireStop(voyageId, input.path("boardingStopId").asLong());
        var to = requireStop(voyageId, input.path("alightingStopId").asLong());
        List.of(new Route(reservation.getVoyageId(), reservation.getBoardingStopOrder(), reservation.getAlightingStopOrder()),
                new Route(voyageId, from.getStopOrder(), to.getStopOrder())).stream()
                .sorted(Comparator.comparing(Route::voyageId).thenComparingInt(Route::from))
                .forEach(route -> segments.lockBookingSegments(route.voyageId(), route.from(), route.to()));
        draft.put("status", "APPLIED");
        applyMove(reservation, from, to, (ObjectNode) draft.path("targetFareSnapshot"), (ObjectNode) reservation.getChangeDetails());
    }

    // JSONB에서 다시 읽은 정수 ID는 표현 폭이 달라도 같은 숫자값이면 동일한 요청이다.
    private static boolean sameScheduleInput(JsonNode stored, JsonNode request) {
        return stored.equals((left, right) -> {
            if (left.isIntegralNumber() && right.isIntegralNumber()) {
                return left.bigIntegerValue().compareTo(right.bigIntegerValue());
            }
            return left.equals(right) ? 0 : 1;
        }, request);
    }

    private ReservationChangeDtos.Result toChangeResult(com.project.rampway.reservations.entity.Reservation reservation,
                                                         java.util.UUID key, JsonNode draft) {
        String status = draft.path("status").asText();
        if ("PENDING_PAYMENT".equals(status)
                && !ReservationChangeService.holdsCapacity(reservation, draft, payments, Instant.now())) status = "EXPIRED";
        return new ReservationChangeDtos.Result(key, reservation.getId(), status, draft.path("previousAmount").asLong(),
                draft.path("newAmount").asLong(), draft.path("additionalAmount").asLong(),
                Instant.parse(draft.path("expiresAt").asText()));
    }

    // 현재 적용하는 수수료는 0원이며 실제 환불은 관리자 승인 이후에 실행된다.
    void requestRefund(SessionPrincipal actor, Long reservationId, java.util.UUID key, long amount) {
        for (var payment : payments.findForUpdateByReservationIdOrderByIdAsc(reservationId)) {
            if (!java.util.Set.of("PAID", "PARTIALLY_REFUNDED").contains(payment.getStatus())) continue;
            var existing = refunds.findByPaymentIdOrderByRequestedAtDescIdDesc(payment.getId());
            long used = existing.stream().filter(refund -> java.util.Set.of("COMPLETED", "REQUESTED", "PROCESSING")
                    .contains(refund.getStatus())).map(Refund::getCancellationAmount).reduce(0L, Math::addExact);
            long refundable = Math.min(amount, Math.max(0L, payment.getAmount() - used));
            if (refundable > 0) {
                refunds.save(new Refund(payment.getId(), actor.memberId(), "schedule:" + key + ":" + payment.getId(),
                        refundable, 0, "항차 변경 차액", Instant.now()));
            }
            amount -= refundable;
            if (amount == 0) return;
        }
        throw unavailable();
    }

    private ObjectNode currentHistory(com.project.rampway.reservations.entity.Reservation reservation) {
        return reservation.getChangeDetails() instanceof ObjectNode node
                ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
    }

    private PreparedMove prepareMove(com.project.rampway.reservations.entity.Reservation reservation,
                                     ReservationDtos.LegSelection destination) {
        return prepareMove(reservation, destination, null, null);
    }

    private PreparedMove prepareMove(com.project.rampway.reservations.entity.Reservation reservation,
                                     ReservationDtos.LegSelection destination, SessionPrincipal actor, String previewId) {
        Long id = reservation.getId();
        var vehicleRows = vehicles.findByReservationIdOrderByIdAsc(id);
        if (vehicleRows.size() > 1 || (vehicleRows.isEmpty() != (previewId == null))) throw unavailable();
        if (!"CONFIRMED".equals(reservation.getStatus())
                || ReservationChangeService.holdsCapacity(reservation, ReservationChangeService.activeChange(reservation),
                    payments, Instant.now())) throw unavailable();
        var oldStart = reservation.getBoardingStopIdReference();
        var oldEnd = reservation.getAlightingStopIdReference();
        if (oldStart.getActualDepartureAt() != null || oldStart.getScheduledDepartureAt() == null
                || !Instant.now().isBefore(oldStart.getScheduledDepartureAt())
                || java.util.Set.of("DEPARTED","ARRIVED","COMPLETED","CANCELLED").contains(oldStart.getStatus())) throw unavailable();
        var from = requireStop(destination.voyageId(), destination.boardingStopId());
        var to = requireStop(destination.voyageId(), destination.alightingStopId());
        if (!Objects.equals(oldStart.getPortId(), from.getPortId()) || !Objects.equals(oldEnd.getPortId(), to.getPortId())
                || from.getStopOrder() >= to.getStopOrder()) throw unavailable();
        var people = passengers.findByReservationIdOrderByIdAsc(id);
        if (people.isEmpty() || people.stream().anyMatch(person -> !"RESERVED".equals(person.getStatus()))) throw unavailable();

        // 같은 목적지로 요청을 재전송하면 변경을 두 번 기록하지 않는다.
        if (reservation.getVoyageId().equals(destination.voyageId())
                && reservation.getBoardingStopId().equals(from.getId())
                && reservation.getAlightingStopId().equals(to.getId())) return null;
        if (reservation.getVoyageId().equals(destination.voyageId())) throw unavailable();

        // 두 항차의 구간을 항차 ID 순으로 잠근 뒤 새 항차의 좌석을 확인한다.
        List.of(new Route(reservation.getVoyageId(), reservation.getBoardingStopOrder(), reservation.getAlightingStopOrder()),
                new Route(destination.voyageId(), from.getStopOrder(), to.getStopOrder())).stream()
                .sorted(Comparator.comparing(Route::voyageId)).forEach(route -> {
                    if (segments.lockBookingSegments(route.voyageId(), route.from(), route.to()).size() != route.to() - route.from())
                        throw unavailable();
                });
        var vehicle = vehicleRows.isEmpty() ? null : vehicleRows.getFirst();
        Long modelId = null;
        if (vehicle != null) {
            modelId = requireMovableVehicleModel(reservation, vehicle);
        }
        var availableRequest = new AvailabilityRequest(destination.voyageId(), from.getId(), to.getId(),
                people.size(), vehicle == null ? 0 : 1, modelId, vehicle == null ? null : vehicle.getPlateNumber(),
                vehicle == null ? null : vehicle.getVehicleId());
        var capacity = availability.getAvailability(availableRequest);
        if (!capacity.available()) throw unavailable();

        // 새 운임을 계산한 스냅샷을 먼저 만든다. 결제 대기에는 기존 명단의 운임을 수정하지 않는다.
        var charges = fares.priceExistingPassengers(from.getPortId(), to.getPortId(),
                people.stream().map(Passenger::getPassengerType).toList());
        long amount = charges.stream().map(ReservationQuoteService.PassengerCharge::amount).reduce(0L, Math::addExact);
        var snapshot = reservation.getFareSnapshot() instanceof ObjectNode node
                ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
        var lines = snapshot.putArray("passengers");
        for (var price : charges) {
            lines.addObject().put("fareId", price.fareId()).put("category", price.category()).put("amount", price.amount());
        }
        snapshot.remove("scheduleVehicle");
        if (vehicle != null) {
            var model = models.findById(modelId).orElseThrow(this::unavailable);
            var policy = space.inspectForSchedule(actor, availableRequest, capacity);
            if (policy == null || policy.allowedSpacePools().isEmpty()) throw unavailable();
            String pool = verifier.verify(new PlacementPreviewVerifier.Request(previewId, destination.voyageId(),
                    from.getId(), to.getId(), modelId, model.getLengthMm(), model.getWidthMm(), model.getHeightMm(),
                    model.getMaxWeightKg(), policy.inputFingerprint(), policy.allowedSpacePools(), policy.segmentRevisions()));
            var fare = fares.priceVehicle(from.getPortId(), to.getPortId(), model, 0);
            var moving = snapshot.putObject("scheduleVehicle").put("id", vehicle.getId()).put("fareId", fare.fareId())
                    .put("amount", fare.amount()).put("pool", pool).put("modelId", modelId)
                    .put("kind", model.getVehicleType()).put("length", model.getLengthMm()).put("width", model.getWidthMm())
                    .put("height", model.getHeightMm()).put("weightKg", model.getMaxWeightKg());
            if ("WHITELIST".equals(pool)) moving.put("whitelistId", policy.whitelist().vehicleId());
            snapshot.put("placementPreviewId", previewId);
            snapshot.putObject("vehicle").put("fareId", fare.fareId()).put("vehicleModelId", modelId).put("amount", fare.amount());
            amount = Math.addExact(amount, fare.amount());
        }
        snapshot.put("totalAmount", amount);
        return new PreparedMove(from, to, people, amount, snapshot);
    }

    // 같은 여객의 예약번호와 원결제를 유지하면서 항차와 운임만 갱신한다.
    private void applyMove(com.project.rampway.reservations.entity.Reservation reservation, VoyageStop from,
                           VoyageStop to, ObjectNode snapshot, ObjectNode history) {
        var people = passengers.findByReservationIdOrderByIdAsc(reservation.getId());
        var lines = snapshot.path("passengers");
        if (people.size() != lines.size()) throw unavailable();
        for (int i = 0; i < people.size(); i++) {
            people.get(i).replaceFare(lines.get(i).path("fareId").asLong(), lines.get(i).path("amount").asLong());
        }
        history.withArray("scheduleMoves").addObject().put("previousVoyageId", reservation.getVoyageId())
                .put("newVoyageId", from.getVoyageId()).put("appliedAt", Instant.now().toString());
        long originalVoyageId = reservation.getVoyageId();
        int originalFrom = reservation.getBoardingStopOrder();
        int originalTo = reservation.getAlightingStopOrder();
        reservation.movePassengerOnlyTrip(from, to, snapshot, history);
        var moving = snapshot.remove("scheduleVehicle");
        reservation.applyPassengerAddition(snapshot.path("totalAmount").asLong(), snapshot);
        if (moving != null) {
            // 예약과 차량의 항차 복합 FK는 같은 트랜잭션의 최종 상태에서 검증한다.
            jdbc.execute("set constraints all deferred");
            var vehicle = vehicles.findByReservationIdOrderByIdAsc(reservation.getId()).stream()
                    .filter(row -> row.getId().equals(moving.path("id").asLong())).findFirst().orElseThrow(this::unavailable);
            requireMovableVehicleModel(reservation, vehicle);
            entities.flush();
            // 출발 항차에서도 차량이 빠졌으므로 기존 배치 입력을 무효화한다.
            jdbc.update("""
                update voyage_segments set placement_input_revision = placement_input_revision + 1
                where voyage_id = ? and segment_order >= ? and segment_order < ?
                """, originalVoyageId, originalFrom, originalTo);
            vehicle.moveReservedVehicle(from.getVoyageId());
            var specs = new com.project.rampway.reservations.entity.ReservationVehicle.Specifications(
                    moving.path("kind").asText(), moving.path("length").asInt(), moving.path("width").asInt(),
                    moving.path("height").asInt(), moving.path("weightKg").decimalValue(), "API");
            vehicle.replaceBeforeCheckIn(vehicle.getVehicleId(), moving.path("fareId").asLong(), vehicle.getPlateNumber(),
                    specs, moving.path("amount").asLong(), moving.path("pool").asText(),
                    moving.hasNonNull("whitelistId") ? moving.path("whitelistId").asLong() : null, Instant.now());
        }
    }

    // 현장 이력과 배치 좌표가 이미 연결된 차량은 고객 일정 변경으로 이동시키지 않는다.
    private Long requireMovableVehicleModel(com.project.rampway.reservations.entity.Reservation reservation,
                                 com.project.rampway.reservations.entity.ReservationVehicle vehicle) {
        if (!"RESERVED".equals(vehicle.getStatus()) || vehicle.getActualWeightKg() != null
                || Boolean.TRUE.equals(jdbc.queryForObject("""
                    select exists(select 1 from vehicle_events where reservation_vehicle_id = ?)
                        or exists(select 1 from vehicle_placements where reservation_vehicle_id = ?)
                        or exists(select 1 from unplaced_vehicles where reservation_vehicle_id = ?)
                        or exists(select 1 from passenger_events where reservation_id = ?)
                    """, Boolean.class, vehicle.getId(), vehicle.getId(), vehicle.getId(), reservation.getId()))) {
            throw unavailable();
        }
        long id = reservation.getFareSnapshot() == null ? 0
                : reservation.getFareSnapshot().path("vehicle").path("vehicleModelId").asLong();
        if (id <= 0) throw unavailable();
        return id;
    }

    private record PreparedMove(VoyageStop from, VoyageStop to, List<Passenger> people, long amount, ObjectNode snapshot) {}

    private VoyageStop requireStop(Long voyageId, Long stopId) {
        return stops.findById(stopId).filter(stop -> voyageId.equals(stop.getVoyageId())).orElseThrow(this::unavailable);
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED, "현재 항차를 변경할 수 없습니다.");
    }

    private record Route(Long voyageId, int from, int to) {}
    public record Result(Long reservationId, Long voyageId, String status) {}
    public record RoundTripRequest(@jakarta.validation.Valid ReservationDtos.LegSelection outbound,
                                   @jakarta.validation.Valid ReservationDtos.LegSelection inbound) {}
    public record RoundTripResult(Result outbound, Result inbound) {}
}
