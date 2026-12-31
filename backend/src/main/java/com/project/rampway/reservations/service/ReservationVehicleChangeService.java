package com.project.rampway.reservations.service;

import com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeInput;
import com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeConfirm;
import com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangePreview;
import com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeResult;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import com.project.rampway.vehicles.service.VehicleService;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 현재 예약을 유지하면서 확정 전 교체 차량의 입력을 공통 DB에 기록한다.
@Service
public class ReservationVehicleChangeService {
    private final ReservationQueryService reservations;
    private final ReservationVehicleRepository reservationVehicles;
    private final VehicleModelRepository models;
    private final VehicleRepository vehicles;
    private final VoyageSegmentRepository segments;
    private final ReservationAvailabilityQueryService availability;
    private final ReservationSpacePolicy space;
    private final PlacementPreviewVerifier verifier;
    private final ReservationQuoteService fares;
    private final PaymentRepository payments;
    private final ReservationScheduleChangeService refunds;
    private final EntityManager entityManager;

    public ReservationVehicleChangeService(ReservationQueryService reservations, ReservationVehicleRepository reservationVehicles,
            VehicleModelRepository models, VehicleRepository vehicles, VoyageSegmentRepository segments,
            ReservationAvailabilityQueryService availability, ReservationSpacePolicy space, PlacementPreviewVerifier verifier,
            ReservationQuoteService fares, PaymentRepository payments, ReservationScheduleChangeService refunds,
            EntityManager entityManager) {
        this.reservations = reservations;
        this.reservationVehicles = reservationVehicles;
        this.models = models;
        this.vehicles = vehicles;
        this.segments = segments;
        this.availability = availability;
        this.space = space;
        this.verifier = verifier;
        this.fares = fares;
        this.payments = payments;
        this.refunds = refunds;
        this.entityManager = entityManager;
    }

    // 교체 입력 저장 → 배치 preview 발급 → confirm 순서다. 이 단계에서는 기존 차량을 바꾸지 않는다.
    @Transactional
    public VehicleChangePreview prepare(SessionPrincipal actor, Long id, VehicleChangeInput input) {
        var reservation = reservations.findAuthorized(actor, id, true);
        var oldVehicle = requireVehicle(reservation, input.reservationVehicleId());
        var draft = inspect(actor, reservation, oldVehicle, input);
        UUID requestId = UUID.randomUUID();
        // AI는 변경 요청 ID로 예약 행의 교체 입력을 읽는다. 번호판을 배치 판정에 복사할 필요는 없다.
        var history = history(reservation);
        var request = history.putObject("vehicleReplacementPreview").put("id", requestId.toString())
                .put("replacementVehicleId", oldVehicle.getId()).put("vehicleModelId", input.vehicleModelId())
                .put("plateNumber", draft.plate()).put("inputFingerprint", draft.context().inputFingerprint())
                .put("expiresAt", Instant.now().plusSeconds(600).toString());
        if (input.savedVehicleId() != null) request.put("savedVehicleId", input.savedVehicleId());
        reservation.recordChanges(history);
        return new VehicleChangePreview(requestId, oldVehicle.getId(), draft.context().allowedSpacePools(),
                draft.context().segmentRevisions(), draft.context().inputFingerprint());
    }

    @Transactional
    public VehicleChangeResult confirm(SessionPrincipal actor, Long id, VehicleChangeConfirm request) {
        var reservation = reservations.findAuthorized(actor, id, true);
        var history = history(reservation);
        // 완료 응답이 유실되면 같은 요청과 판정 ID로 원래 결과를 돌려준다.
        for (var event : history.path("vehicleReplacements")) {
            if (request.requestId().toString().equals(event.path("id").asText())) {
                if (!request.previewId().equals(event.path("previewId").asText())) throw unavailable();
                return new VehicleChangeResult(request.requestId(), "APPLIED", event.path("newTotalAmount").asLong(),
                        event.path("refundAmount").asLong(), Math.max(0, event.path("fareDifference").asLong()));
            }
        }
        var pending = history.path("passengerAdditions").path(request.requestId().toString());
        if ("VEHICLE".equals(pending.path("kind").asText())) {
            if (!request.previewId().equals(pending.path("previewId").asText())) throw unavailable();
            String status = pending.path("status").asText();
            if ("PENDING_PAYMENT".equals(status)
                    && !ReservationChangeService.holdsCapacity(reservation, pending, payments, Instant.now())) status = "EXPIRED";
            return new VehicleChangeResult(request.requestId(), status, pending.path("newAmount").asLong(), 0,
                    pending.path("additionalAmount").asLong());
        }
        var recorded = history.path("vehicleReplacementPreview");
        if (!request.requestId().toString().equals(recorded.path("id").asText())
                || !Instant.now().isBefore(Instant.parse(recorded.path("expiresAt").asText()))) throw unavailable();
        var oldVehicle = requireVehicle(reservation, recorded.path("replacementVehicleId").asLong());
        if (!Objects.equals(oldVehicle.getId(), recorded.path("replacementVehicleId").asLong())) throw unavailable();
        // 같은 구간을 잠근 뒤 원래 차량만 제외하고 공간·중량·그룹 한도를 다시 확인한다.
        int from = reservation.getBoardingStopOrder();
        int to = reservation.getAlightingStopOrder();
        if (segments.lockBookingSegments(reservation.getVoyageId(), from, to).size() != to - from) throw unavailable();
        var input = new VehicleChangeInput(recorded.path("vehicleModelId").asLong(), recorded.path("plateNumber").asText(),
                recorded.hasNonNull("savedVehicleId") ? recorded.path("savedVehicleId").asLong() : null);
        var draft = inspect(actor, reservation, oldVehicle, input);
        if (!draft.context().inputFingerprint().equals(recorded.path("inputFingerprint").asText())) throw unavailable();
        long delta = Math.subtractExact(draft.fare().amount(), oldVehicle.getFareAmount());
        var specs = draft.specs();
        var context = draft.context();
        String pool = verifier.verify(new PlacementPreviewVerifier.Request(request.previewId(), reservation.getVoyageId(),
                reservation.getBoardingStopId(), reservation.getAlightingStopId(), input.vehicleModelId(),
                specs.lengthMm(), specs.widthMm(), specs.heightMm(), specs.weightKg(),
                context.inputFingerprint(), context.allowedSpacePools(), context.segmentRevisions()));
        if (delta > 0) {
            // 대기 중에는 원본 차량을 유지하고 구간의 신규 차량 접수를 잠시 보류한다.
            var expires = holdDeadline(reservation, recorded);
            long total = Math.addExact(reservation.getTotalAmount(), delta);
            var pendingChange = history.withObject("/passengerAdditions").putObject(request.requestId().toString())
                    .put("kind", "VEHICLE").put("status", "PENDING_PAYMENT").put("id", request.requestId().toString())
                    .put("previewId", request.previewId()).put("expiresAt", expires.toString())
                    .put("previousAmount", reservation.getTotalAmount()).put("newAmount", total)
                    .put("additionalAmount", delta).put("vehicleRowId", oldVehicle.getId())
                    .put("modelId", input.vehicleModelId()).put("fareId", draft.fare().fareId())
                    .put("vehicleFare", draft.fare().amount()).put("plate", draft.plate())
                    .put("group", specs.vehicleType()).put("length", specs.lengthMm()).put("width", specs.widthMm())
                    .put("height", specs.heightMm()).put("weight", specs.weightKg()).put("pool", pool)
                    .put("extraWeightKg", specs.weightKg().subtract(oldVehicle.weightForCapacityKg()).max(java.math.BigDecimal.ZERO));
            if (input.savedVehicleId() != null) pendingChange.put("savedVehicleId", input.savedVehicleId());
            if ("WHITELIST".equals(pool)) pendingChange.put("whitelistId", context.whitelist().vehicleId());
            history.put("activePassengerAddition", request.requestId().toString());
            history.remove("vehicleReplacementPreview");
            reservation.recordChanges(history);
            return new VehicleChangeResult(request.requestId(), "PENDING_PAYMENT", total, 0, delta);
        }
        if (delta < 0) refunds.requestRefund(actor, id, request.requestId(), -delta);
        return applyReplacement(reservation, oldVehicle, history, request.requestId(), request.previewId(), input,
                draft.plate(), specs, draft.fare(), pool, "WHITELIST".equals(pool) ? context.whitelist().vehicleId() : null, delta);
    }

    // 승인 거래에 묶인 제원만 사용하고 새로운 AI 호출 없이 이미 확보한 차량을 반영한다.
    void completePaidReplacement(Reservation reservation, ObjectNode draft) {
        int from = reservation.getBoardingStopOrder();
        int to = reservation.getAlightingStopOrder();
        if (segments.lockBookingSegments(reservation.getVoyageId(), from, to).size() != to - from) throw unavailable();
        var oldVehicle = reservationVehicles.findByReservationIdOrderByIdAsc(reservation.getId()).stream()
                .filter(row -> row.getId().equals(draft.path("vehicleRowId").asLong())
                        && "RESERVED".equals(row.getStatus()) && row.getActualWeightKg() == null)
                .findFirst().orElseThrow(this::unavailable);
        var specs = new ReservationVehicle.Specifications(draft.path("group").asText(), draft.path("length").asInt(),
                draft.path("width").asInt(), draft.path("height").asInt(), draft.path("weight").decimalValue(), "API");
        var input = new VehicleChangeInput(draft.path("modelId").asLong(), draft.path("plate").asText(),
                draft.hasNonNull("savedVehicleId") ? draft.path("savedVehicleId").asLong() : null);
        var fare = new ReservationQuoteService.VehicleCharge(draft.path("fareId").asLong(), draft.path("vehicleFare").asLong());
        draft.put("status", "APPLIED");
        applyReplacement(reservation, oldVehicle, (ObjectNode) reservation.getChangeDetails(),
                UUID.fromString(draft.path("id").asText()), draft.path("previewId").asText(), input, input.plateNumber(),
                specs, fare, draft.path("pool").asText(),
                draft.hasNonNull("whitelistId") ? draft.path("whitelistId").asLong() : null,
                draft.path("additionalAmount").asLong());
    }

    // 차량 접수 마감과 판정 요청 만료를 넘기지 않는 짧은 결제 기한을 사용한다.
    private Instant holdDeadline(Reservation reservation, com.fasterxml.jackson.databind.JsonNode recorded) {
        Instant now = Instant.now();
        Instant expires = now.plusSeconds(300);
        var stop = reservation.getBoardingStopIdReference();
        for (var limit : new Instant[]{Instant.parse(recorded.path("expiresAt").asText()),
                stop.getVoyageIdReference().onlineBookingDeadline(), stop.getReservationDeadlineAt(),
                stop.getScheduledDepartureAt()}) {
            if (limit != null && limit.isBefore(expires)) expires = limit;
        }
        if (!expires.isAfter(now)) throw unavailable();
        return expires;
    }

    private VehicleChangeResult applyReplacement(Reservation reservation, ReservationVehicle oldVehicle, ObjectNode history,
            UUID requestId, String previewId, VehicleChangeInput input, String plate, ReservationVehicle.Specifications specs,
            ReservationQuoteService.VehicleCharge fare, String pool, Long whitelistId, long delta) {
        var fares = reservation.getFareSnapshot() instanceof ObjectNode node
                ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
        if (fares.path("vehicles").isArray()) {
            for (var line : fares.withArray("vehicles")) {
                if (oldVehicle.getPlateNumber().equals(line.path("plateNumber").asText())) {
                    ((ObjectNode) line).put("fareId", fare.fareId()).put("vehicleModelId", input.vehicleModelId())
                            .put("amount", fare.amount()).put("plateNumber", plate).put("allocatedSpacePool", pool);
                }
            }
        } else fares.putObject("vehicle").put("fareId", fare.fareId()).put("vehicleModelId", input.vehicleModelId()).put("amount", fare.amount());
        fares.put("placementPreviewId", previewId);
        long total = Math.addExact(reservation.getTotalAmount(), delta);
        fares.put("totalAmount", total);
        history.remove("vehicleReplacementPreview");
        history.withArray("vehicleReplacements").addObject().put("id", requestId.toString())
                .put("appliedAt", Instant.now().toString()).put("fareDifference", delta)
                .put("previewId", previewId).put("newTotalAmount", total).put("refundAmount", Math.max(0, -delta));
        reservation.recordChanges(history);
        reservation.applyPassengerAddition(total, fares);
        // DB 그룹 검사가 새 모델 ID를 읽을 수 있도록 먼저 운임 스냅샷을 기록한다.
        entityManager.flush();
        oldVehicle.setVehicleModelId(input.vehicleModelId());
        oldVehicle.replaceBeforeCheckIn(input.savedVehicleId(), fare.fareId(), plate, specs,
                fare.amount(), pool, whitelistId, Instant.now());
        return new VehicleChangeResult(requestId, "APPLIED", total, Math.max(0, -delta), Math.max(0, delta));
    }

    private Draft inspect(SessionPrincipal actor, Reservation reservation, ReservationVehicle oldVehicle, VehicleChangeInput input) {
        String plate = VehicleService.normalizePlate(input.plateNumber());
        if (reservationVehicles.findByReservationIdOrderByIdAsc(reservation.getId()).stream().anyMatch(row ->
                !row.getId().equals(oldVehicle.getId()) && plate.equals(row.getPlateNumber()))) throw unavailable();
        if (input.savedVehicleId() != null) {
            if (actor.role() != Role.USER) throw ApiException.forbidden();
            var owned = vehicles.findByIdAndMemberIdAndDeletedAtIsNull(input.savedVehicleId(), actor.memberId())
                    .orElseThrow(this::unavailable);
            if (!plate.equals(owned.getPlateNumber()) || !input.vehicleModelId().equals(owned.getVehicleModelId())) throw unavailable();
        }
        var model = models.findById(input.vehicleModelId()).orElseThrow(this::unavailable);
        var request = new AvailabilityRequest(reservation.getVoyageId(), reservation.getBoardingStopId(),
                reservation.getAlightingStopId(), 0, 1, input.vehicleModelId(), plate, input.savedVehicleId());
        var capacity = availability.getAvailability(request, oldVehicle.getId());
        if (!capacity.available()) throw unavailable();
        var context = space.inspect(actor, request, capacity, oldVehicle.getId());
        if (context == null || context.allowedSpacePools().isEmpty()) throw unavailable();
        var charge = fares.priceVehicle(reservation.getBoardingStopIdReference().getPortId(),
                reservation.getAlightingStopIdReference().getPortId(), model, 0);
        return new Draft(plate, ReservationVehicle.Specifications.forBooking(model), charge, context);
    }

    private ReservationVehicle requireVehicle(Reservation reservation, Long vehicleId) {
        reservations.requireSingleLegModification(reservation);
        if (!"CONFIRMED".equals(reservation.getStatus())
                || ReservationChangeService.holdsCapacity(reservation, ReservationChangeService.activeChange(reservation),
                        payments, Instant.now())) throw unavailable();
        var rows = reservationVehicles.findByReservationIdOrderByIdAsc(reservation.getId());
        var chosen = vehicleId == null ? (rows.size() == 1 ? rows.getFirst() : null)
                : rows.stream().filter(row -> vehicleId.equals(row.getId())).findFirst().orElse(null);
        if (chosen == null || !"RESERVED".equals(chosen.getStatus()) || chosen.getActualWeightKg() != null) throw unavailable();
        return chosen;
    }

    private ObjectNode history(Reservation reservation) {
        return reservation.getChangeDetails() instanceof ObjectNode node ? node.deepCopy() : JsonNodeFactory.instance.objectNode();
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.RESERVATION_CHANGE_NOT_ALLOWED, "현재 차량을 교체할 수 없습니다.");
    }

    private record Draft(String plate, ReservationVehicle.Specifications specs, ReservationQuoteService.VehicleCharge fare,
                         ReservationSpacePolicy.Context context) {}

}
