package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.placement.admin.service.PlacementEngineClient;
import com.project.rampway.placement.admin.service.PlacementPlanService;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.service.VehicleService;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 온라인 다중 차량·현장 차량·다중 차량 일정 변경이 공유하는 사전 검증 서비스.
 * 입력 확인 → 모델/소유권 확인 → 전체 중량 및 누적 공간/차종 검사 → 전체 배치 판정을 수행한다.
 * 이 서비스의 Prepared/Vehicle은 내부 계산 결과이며 HTTP 계약은 ReservationDtos에서 관리한다.
 * 최종 예약 저장 트랜잭션은 생성/변경 서비스가 담당한다.
 */
@Service
public class BatchVehicleBookingService {
    private final VehicleModelRepository models;
    private final VehicleService vehicles;
    private final ReservationAvailabilityQueryService availability;
    private final ReservationSpacePolicy policy;
    private final PlacementService placement;
    private final PlacementEngineClient engine;
    private final PlacementPlanService plans;
    private final VoyageStopRepository stops;
    private final PlacementPreviewVerifier verifier;
    private final JwtTokens tokens;
    private final ObjectMapper json;

    public BatchVehicleBookingService(VehicleModelRepository models, VehicleService vehicles,
            ReservationAvailabilityQueryService availability, ReservationSpacePolicy policy, PlacementService placement,
            PlacementEngineClient engine, PlacementPlanService plans, VoyageStopRepository stops,
            PlacementPreviewVerifier verifier, JwtTokens tokens, ObjectMapper json) {
        this.models = models;
        this.vehicles = vehicles;
        this.availability = availability;
        this.policy = policy;
        this.placement = placement;
        this.engine = engine;
        this.plans = plans;
        this.stops = stops;
        this.verifier = verifier;
        this.tokens = tokens;
        this.json = json;
    }

    public record Vehicle(ReservationDtos.VehicleInput input, String plate, VehicleModel model,
            ReservationVehicle.Specifications specs, String pool, ReservationSpacePolicy.Context context) {}
    public record Prepared(ReservationDtos.LegSelection leg, int passengers, List<Vehicle> vehicles, String fingerprint) {}

    public Prepared prepare(SessionPrincipal actor, ReservationDtos.LegSelection leg, int passengers,
            List<ReservationDtos.VehicleInput> inputs) {
        return prepare(actor, leg, passengers, inputs, false);
    }

    // 현장은 온라인 접수 마감 대신 승선/출항 마감을 적용한다. 모델·공간·차종 한도 검사는 공통이다.
    public Prepared prepareOnsite(SessionPrincipal actor, ReservationDtos.LegSelection leg, int passengers,
            List<ReservationDtos.VehicleInput> inputs) {
        return prepare(actor, leg, passengers, inputs, true);
    }

    private Prepared prepare(SessionPrincipal actor, ReservationDtos.LegSelection leg, int passengers,
            List<ReservationDtos.VehicleInput> inputs, boolean onsite) {
        if (actor == null || leg == null || leg.voyageId() == null || leg.boardingStopId() == null
                || leg.alightingStopId() == null || passengers < 1 || passengers > 100
                || inputs == null || inputs.isEmpty() || inputs.size() > 10) throw invalid();
        var resolved = new ArrayList<Vehicle>();
        var plates = new HashSet<String>();
        var drivers = new HashSet<Integer>();
        for (var input : inputs) {
            if (input == null || input.plateNumber() == null || input.driverPassengerIndex() == null
                    || input.driverPassengerIndex() < 0 || input.driverPassengerIndex() >= passengers
                    || !drivers.add(input.driverPassengerIndex()) || (input.rate() != null && (input.rate() < 0 || input.rate() > 3))) throw invalid();
            String plate = VehicleService.normalizePlate(input.plateNumber());
            if (plate.isBlank() || plate.length() > 20 || !plates.add(plate)) throw invalid();
            var model = vehicles.resolveBookingModel(actor, input.vehicleModelId(), plate, input.savedVehicleId());
            var specs = ReservationVehicle.Specifications.forBooking(model);
            resolved.add(new Vehicle(input, plate, model, specs, null, null));
        }
        // 개별 차량이 각각 들어갈 수 있어도 합계가 초과할 수 있으므로 전체 차량 중량을 먼저 확보한다.
        BigDecimal totalWeight = resolved.stream().map(v -> v.specs().weightKg()).reduce(BigDecimal.ZERO, BigDecimal::add);
        // 아직 DB에 저장하지 않은 앞선 차량도 다음 차량의 공간·보호 중량·차종 대수 계산에 포함한다.
        var pending = new ArrayList<ReservationSpacePolicy.VehicleInput>();
        var result = new ArrayList<Vehicle>();
        var binding = new StringBuilder(actor.toString()).append('|').append(leg).append('|').append(passengers);
        for (var vehicle : resolved) {
            var request = new AvailabilityRequest(leg.voyageId(), leg.boardingStopId(), leg.alightingStopId(), passengers,
                    1, vehicle.model().getId(), vehicle.plate(), vehicle.input().savedVehicleId());
            var capacity = onsite ? availability.getOnsiteAvailability(request) : availability.getAvailability(request);
            if (!capacity.available() || capacity.remainingPassengers() < passengers || capacity.remainingVehicles() < inputs.size()) throw unavailable();
            for (var segment : capacity.segments()) {
                if (segment.remainingVehicleWeightKg().compareTo(totalWeight) < 0) throw unavailable();
            }
            var context = policy.inspectBatch(actor, request, capacity, pending);
            if (context == null || context.allowedSpacePools().isEmpty() || context.inputFingerprint() == null) {
                if (context != null && "VEHICLE_GROUP_SEGMENT_LIMIT".equals(context.failureReason()))
                    throw new ApiException(ErrorCode.VEHICLE_GROUP_SEGMENT_LIMIT);
                throw unavailable();
            }
            // 정책이 정한 자격 우선순위에서 사용 가능한 첫 공간 풀을 선택한다. 프런트가 풀을 지정하지 않는다.
            String pool = context.allowedSpacePools().getFirst();
            String group = models.bookingGroup(
                    vehicle.model().getVehicleType(), vehicle.model().getMaxWeightKg(), vehicle.model().getModelName());
            pending.add(new ReservationSpacePolicy.VehicleInput(-(long) pending.size() - 1, pool,
                    vehicle.specs().lengthMm(), vehicle.specs().widthMm(), vehicle.specs().heightMm(),
                    vehicle.specs().weightKg(), null, "RESERVED", group));
            result.add(new Vehicle(vehicle.input(), vehicle.plate(), vehicle.model(), vehicle.specs(), pool, context));
            binding.append('|').append(vehicle.input()).append('|').append(vehicle.plate()).append('|')
                    .append(vehicle.specs()).append('|').append(pool).append('|').append(context.inputFingerprint());
        }
        return new Prepared(leg, passengers, List.copyOf(result), tokens.digest("booking-batch-v1", binding.toString()));
    }

    // 기존 차량과 신규 차량 전체를 한 배치 입력으로 만든다. 임시 ID는 판정용이며 DB 차량 ID로 저장하지 않는다.
    // 엔진 입력에는 번호판·승객 이름을 넣지 않고 모델 제원·승하선 순서·공간 풀을 전달한다.
    public ObjectNode engineInput(Prepared prepared) {
        var leg = prepared.leg();
        var input = placement.previewSnapshot(leg.voyageId(), leg.boardingStopId());
        var exit = stops.findById(leg.alightingStopId()).orElseThrow(BatchVehicleBookingService::invalid);
        long maxId = 0;
        for (var row : input.path("vehicles")) maxId = Math.max(maxId, row.path("id").asLong());
        var rows = input.withArray("vehicles");
        var ids = input.putArray("batchVehicleIds");
        for (var vehicle : prepared.vehicles()) {
            long id = Math.addExact(maxId, 1); maxId = id; ids.add(id);
            PlacementService.appendPreviewVehicle(rows, id, vehicle.model().getId(), vehicle.specs(),
                    input.path("currentStopOrder").asInt(), exit.getStopOrder()).put("allocatedSpacePool", vehicle.pool());
        }
        placement.attachPreviewContract(input);
        input.set("fullManifest", rows.deepCopy());
        return input;
    }

    // 일부 차량만 배치된 추천은 성공으로 보지 않는다. 신규 차량 전부를 포함하고 validate까지 통과해야 한다.
    public tools.jackson.databind.JsonNode validatePlacement(ObjectNode input) {
        var response = engine.request("recommend", input);
        for (var candidate : response.path("candidates")) {
            var placed = new HashSet<Long>();
            for (var move : candidate.path("placements")) placed.add(move.path("reservationVehicleId").asLong());
            boolean complete = true;
            for (var id : input.path("batchVehicleIds")) complete &= placed.contains(id.asLong());
            if (!complete) continue;
            // 추천 응답은 deckId, 공통 검증 요청은 plan.placements[].vesselDeckId를 사용한다.
            // 같은 좌표와 순서를 그대로 넘겨 실제 엔진이 전체 후보를 재검증하도록 한다.
            var validation = input.deepCopy();
            var moves = candidate.path("placements").deepCopy();
            for (var move : moves) {
                if (move instanceof ObjectNode row && !row.hasNonNull("vesselDeckId") && row.hasNonNull("deckId"))
                    row.set("vesselDeckId", row.get("deckId"));
            }
            validation.putObject("plan").set("placements", moves);
            if (engine.request("validate", validation).path("valid").asBoolean()) return candidate;
        }
        throw unavailable();
    }

    @Transactional
    public ReservationDtos.PlacementPreview preview(SessionPrincipal actor, ReservationDtos.BatchPlacementPreviewRequest request) {
        if (request == null || actor == null || !(actor.role() == Role.USER
                || (actor.role() == Role.GUEST && ("CREATE".equals(actor.guestPurpose())
                || "PREVIEW".equals(actor.guestPurpose()))))) throw ApiException.forbidden();
        if (request.leg() == null || request.leg().voyageId() == null) throw invalid();
        policy.requireOnlineOpen(request.leg().voyageId());
        var prepared = prepare(actor, request.leg(), request.passengers(), request.vehicles());
        return previewPrepared(actor, prepared);
    }

    // VIRTUAL/DRAFT 판정은 10분간 유효하다. fingerprint로 세션·전체 입력·현재 점유/구간 버전을 함께 묶는다.
    public ReservationDtos.PlacementPreview previewPrepared(SessionPrincipal actor, Prepared prepared) {
        var input = engineInput(prepared);
        var candidate = validatePlacement(input);
        String id = UUID.randomUUID().toString();
        input.put("previewId", id).put("batchFingerprint", prepared.fingerprint());
        long plan = plans.insertPlan(prepared.leg().boardingStopId(), prepared.leg().voyageId(), input.path("vesselId").asLong(),
                null, null, null, "VIRTUAL", input, actor.memberId());
        var verdict = json.createObjectNode().put("available", true).put("expiresAt", Instant.now().plusSeconds(600).toString());
        verdict.set("candidate", candidate); plans.saveValidation(plan, verdict);
        return new ReservationDtos.PlacementPreview(true, id);
    }

    // 호출 조건: 생성/변경 서비스의 쓰기 트랜잭션에서 대상 구간을 잠그고 prepare를 다시 계산한 뒤 호출한다.
    // 소비 기록도 같은 트랜잭션에 속하므로 뒤의 차량 저장이 실패하면 판정 소비까지 함께 롤백된다.
    public void consume(String previewId, Prepared prepared) {
        verifier.verifyBatch(previewId, prepared.leg().voyageId(), prepared.leg().boardingStopId(), prepared.fingerprint());
    }

    private static ApiException invalid() { return new ApiException(ErrorCode.INVALID_INPUT); }
    private static ApiException unavailable() { return new ApiException(ErrorCode.RESERVATION_CAPACITY_CHANGED); }
}
