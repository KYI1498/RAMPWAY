package com.project.rampway.placement.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.dto.AdminPage;
import jakarta.validation.Validator;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.placement.gateway.PlacementEngine;
import com.project.rampway.placement.dto.PlacementJobResponse;
import com.project.rampway.placement.dto.UnplacedVehicleResponse;
import com.project.rampway.placement.repository.PlacementInputRepository;
import com.project.rampway.placement.repository.PlacementJobRepository;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.UnplacedVehicleRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 담당 선박의 차량 배치안과 추천 작업을 관리하고 승인 전 검증을 수행합니다. */
@Service
@Transactional(readOnly = true)
public class PlacementService {
    private final ObjectMapper json;
    private final RampwayMemberRepository members;
    private final PlacementPlanRepository placementPlans;
    private final PlacementJobRepository jobs;
    private final PlacementInputRepository inputs;
    private final UnplacedVehicleRepository unplacedVehicles;
    private final PlacementEngine engine;
    private final Validator validator;
    private final boolean queueEnabled;
    private final TransactionTemplate transaction;

    PlacementService(ObjectMapper json, RampwayMemberRepository members,
                     PlacementPlanRepository placementPlans, UnplacedVehicleRepository unplacedVehicles,
                     PlacementJobRepository jobs, PlacementInputRepository inputs,
                     PlacementEngine engine, Validator validator, PlatformTransactionManager transactionManager,
                     @Value("${rampway.placement.queue-enabled:false}") boolean queueEnabled) {
        this.json = json;
        this.members = members;
        this.placementPlans = placementPlans;
        this.jobs = jobs;
        this.inputs = inputs;
        this.unplacedVehicles = unplacedVehicles;
        this.engine = engine;
        this.validator = validator;
        this.queueEnabled = queueEnabled;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public enum Mode { FINAL, VIRTUAL, REARRANGEMENT }
    public record Move(@NotNull @Positive Long reservationVehicleId, @NotNull @Positive Long deckId,
                       @NotNull @PositiveOrZero Integer xMm, @NotNull @PositiveOrZero Integer yMm,
                       @NotNull @Min(0) @Max(359) Integer rotationDeg,
                       boolean isFixed, @Positive Integer loadingOrder, @Positive Integer unloadingOrder) {}
    public record Draft(@NotNull @Positive Long voyageStopId, @NotNull Mode executionMode,
                        @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}
    public record Revision(@Positive int revision, @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}
    public record Decision(@Positive int revision, @Size(max = 500) String reason) {}
    private record Stop(long id, long voyage, long vessel, int order, boolean writable) {}
    private record Plan(long id, long stop, int revision, String status, Mode mode) {}

    public JsonNode input(long actor, long stopId) {
        return snapshot(scope(actor, stopId));
    }

    /** 같은 스냅샷에서 배치안 좌표와 기록된 실제 좌표를 구분해 조회합니다. */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public JsonNode scene(long actor, long stopId, Long planId) {
        var stop = scope(actor, stopId);
        var scene = snapshot(stop);
        var coordinates = scene.putObject("coordinateSystem");
        coordinates.put("reference", "DECK_LOCAL").put("lengthUnit", "mm").put("rotationUnit", "deg")
                .put("minRotationDeg", 0).put("maxRotationDeg", 359);

        Long selected = planId == null ? placementPlans.findApprovedId(stopId).orElse(null) : planId;
        var positions = new java.util.HashMap<Long, JsonNode>();
        if (selected != null) {
            var plan = placementPlans.findPlan(selected).filter(candidate -> candidate.stop() == stopId)
                    .orElseThrow(() -> new AdminRequestException(HttpStatus.NOT_FOUND, "PLACEMENT_NOT_FOUND",
                            "해당 기항지의 배치안을 찾을 수 없습니다."));
            scene.putObject("plan").put("id", selected).put("status", plan.status())
                    .put("revision", plan.revision()).put("executionMode", plan.mode());
            for (var placement : camelRows(placementPlans.findPlacements(selected))) {
                var position = json.createObjectNode();
                position.set("deckId", placement.get("vesselDeckId"));
                position.set("xMm", placement.get("xMm"));
                position.set("yMm", placement.get("yMm"));
                position.set("rotationDeg", placement.get("rotationDeg"));
                positions.put(placement.path("reservationVehicleId").asLong(), position);
            }
        } else {
            scene.putNull("plan");
        }
        var vehicles = json.createArrayNode();
        for (var entry : scene.path("vehicles")) {
            if (entry.path("boardingStopOrder").asInt() > stop.order) continue;
            var vehicle = (ObjectNode) entry;
            var position = positions.get(vehicle.path("id").asLong());
            vehicle.set("plannedPosition", position);
            vehicles.add(vehicle);
        }
        scene.set("vehicles", vehicles);
        return scene;
    }

    public AdminPage<JsonNode> list(long actor, long stopId, int page, int size) {
        scope(actor, stopId);
        long total = placementPlans.countByStopId(stopId);
        var content = placementPlans.findPageByStopId(stopId, page, size).stream()
                .<JsonNode>map(this::camel).toList();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    public JsonNode detail(long actor, long id) {
        scope(actor, plan(id).stop);
        return detail(id);
    }

    public List<UnplacedVehicleResponse> unplaced(long actor, long id) {
        scope(actor, plan(id).stop);
        return unplacedVehicles.findByPlanId(id);
    }

    @Transactional
    public JsonNode create(long actor, Draft request) {
        var stop = writable(scopeForUpdate(actor, request.voyageStopId));
        inputs.lockLayout(stop.vessel);
        return detail(insert(actor, stop, request.executionMode, null, null, null, request.placements, snapshot(stop)));
    }

    /** revision 충돌을 확인하고 초안을 갱신하거나 새 버전을 생성합니다. */
    @Transactional
    public JsonNode change(long actor, long id, Revision request, boolean newVersion) {
        var stop = writable(scopeForUpdate(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, request.revision);
        inputs.lockLayout(stop.vessel);
        if (newVersion) {
            return detail(insert(actor, stop, current.mode, id, null, null, request.placements, snapshot(stop)));
        }
        requireDraft(current);
        placementPlans.deletePlacements(id);
        saveMoves(stop, id, request.placements, true);
        placementPlans.advanceRevision(id);
        return detail(id);
    }

    /** 검증은 트랜잭션 밖에서 실행하고 저장 직전 입력이 유지됐는지 확인합니다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode validate(long actor, long id, int revision) {
        return validateAndSave(actor, id, revision, false);
    }

    /** 승인 시 이전 승인안을 같은 트랜잭션에서 대체하고 반려 시 사유를 기록합니다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode decide(long actor, long id, Decision request, boolean approve) {
        if (approve) {
            return validateAndSave(actor, id, request.revision, true);
        }
        return transaction.execute(status -> {
            writable(scopeForUpdate(actor, plan(id).stop));
            var current = plan(id);
            requireRevision(current, request.revision);
            requireDraft(current);
            if (request.reason == null || request.reason.isBlank()) {
                throw new AdminRequestException(HttpStatus.BAD_REQUEST, "REJECTION_REASON_REQUIRED", "반려 사유를 입력해 주세요.");
            }
            placementPlans.reject(current.id, actor, request.reason.strip());
            return detail(current.id);
        });
    }

    /** 엔진 호출 전에 잠금을 해제하고 응답을 저장하기 직전 최신 입력과 비교합니다. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode recommend(long actor, long stopId, Mode mode) {
        var input = transaction.execute(status -> recommendationInput(writable(scopeForUpdate(actor, stopId)), mode));
        var result = engine.request("recommend", input).path("candidates");
        return transaction.execute(status -> {
            var stop = writable(scopeForUpdate(actor, stopId));
            requireSameInput(input, recommendationInput(stop, mode));
            long job = jobs.insertSucceeded(stop.id, stop.voyage, actor, input, mode.name());
            storeCandidates(actor, stop, mode, job, input, result);
            return jobResult(job);
        });
    }

    /** 대기 작업에 엔진 입력과 배치 모드를 저장합니다. */
    @Transactional
    public JsonNode enqueue(long actor, long stopId, Mode mode) {
        if (!queueEnabled) {
            throw new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE, "PLACEMENT_QUEUE_DISABLED",
                    "Enable the placement worker before using asynchronous jobs.");
        }
        var stop = writable(scopeForUpdate(actor, stopId));
        ObjectNode input = recommendationInput(stop, mode);
        long job = jobs.insertQueued(stop.id, stop.voyage, actor, input, mode.name());
        return jobRow(job);
    }

    @Transactional
    public JsonNode cancel(long actor, long id) {
        scopeForUpdate(actor, jobStop(id));
        int changed = jobs.cancelPending(id);
        var job = jobRow(id);
        if (changed == 0 && !"CANCELLED".equals(job.path("status").asString())) {
            throw conflict("PLACEMENT_JOB_FINISHED", "Only queued or running jobs can be cancelled.");
        }
        return job;
    }

    /** 최신 입력이 같고 작업이 실행 중일 때만 후보를 저장합니다. */
    @Transactional
    public void finishQueued(long actor, long stopId, Mode mode, long job, JsonNode input, JsonNode candidates) {
        var stop = writable(scopeForUpdate(actor, stopId));
        String status = jobs.statusForUpdate(job);
        if (!"RUNNING".equals(status)) {
            return;
        }
        requireSameInput(input, recommendationInput(stop, mode));
        storeCandidates(actor, stop, mode, job, input, candidates);
        jobs.markSucceeded(job);
    }

    private void storeCandidates(long actor, Stop stop, Mode mode, long job, JsonNode input, JsonNode result) {
        if (!result.isArray() || result.isEmpty() || result.size() > 3) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "Expected between one and three placement candidates.");
        }
        for (int index = 0; index < result.size(); index++) {
            var placements = result.get(index).path("placements");
            if (!placements.isArray() || placements.size() > 500) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "A candidate must include a placements array.");
            }
            List<Move> moves;
            try {
                moves = json.readerForListOf(Move.class).readValue(placements);
            } catch (tools.jackson.core.JacksonException exception) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned malformed vehicle placements.");
            }
            if (moves.stream().anyMatch(move -> move == null || !validator.validate(move).isEmpty())) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned out-of-range or missing placement fields.");
            }
            long planId = insert(actor, stop, mode, null, job, index + 1, moves, input);
            storeUnplacedReasons(planId, result.get(index).path("unplacedVehicles"));
        }
    }

    private void storeUnplacedReasons(long planId, JsonNode reasons) {
        if (reasons.isMissingNode() || reasons.isNull()) return;
        if (!reasons.isArray() || reasons.size() > 500) {
            throw invalidUnplacedResult();
        }
        Set<Long> seen = new HashSet<>();
        for (var item : reasons) {
            var vehicleId = item.path("reservationVehicleId");
            var details = item.path("details");
            String reason = item.path("reasonCode").asString("");
            if (!vehicleId.isIntegralNumber() || !vehicleId.canConvertToLong() || vehicleId.asLong() <= 0
                    || !seen.add(vehicleId.asLong()) || !reason.matches("[A-Z0-9_]{1,50}")
                    || !(details.isMissingNode() || details.isNull() || details.isObject())) {
                throw invalidUnplacedResult();
            }
            if (placementPlans.recordEngineUnplacedReason(planId, vehicleId.asLong(), reason,
                    details.isObject() ? details : json.createObjectNode()) != 1) {
                throw invalidUnplacedResult();
            }
        }
    }

    private AdminRequestException invalidUnplacedResult() {
        return new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                "배치 엔진의 미배치 차량 또는 사유가 올바르지 않습니다.");
    }

    public PlacementJobResponse jobStatus(long actor, long id) {
        scope(actor, jobStop(id));
        return json.treeToValue(jobRow(id), PlacementJobResponse.class);
    }

    public JsonNode result(long actor, long id) {
        scope(actor, jobStop(id));
        return jobResult(id);
    }

    private long jobStop(long id) {
        return jobs.findStopId(id).orElseThrow(PlacementService::missing);
    }

    private JsonNode jobResult(long job) {
        ObjectNode result = json.createObjectNode();
        result.set("job", jobRow(job));
        var candidates = result.putArray("candidates");
        placementPlans.findCandidateIds(job).forEach(id -> candidates.add(detail(id)));
        return result;
    }

    private JsonNode jobRow(long job) {
        return camel(jobs.findRow(job));
    }

    private Stop scope(long actor, long stop) {
        return findScope(actor, stop, false);
    }

    private Stop scopeForUpdate(long actor, long stop) {
        return findScope(actor, stop, true);
    }

    private Stop findScope(long actor, long stop, boolean lockForUpdate) {
        var member = lockForUpdate ? members.findByIdForUpdate(actor) : members.findById(actor);
        if (member.filter(value -> value.getStatus() == MemberStatus.ACTIVE
                && value.getRole() == MemberRole.VESSEL_MANAGER).isEmpty()) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "PLACEMENT_FORBIDDEN", "Vessel manager access required.");
        }
        return inputs.findAssignedStop(actor, stop, lockForUpdate).map(value -> new Stop(value.id(), value.voyage(), value.vessel(), value.order(), value.writable()))
                .orElseThrow(PlacementService::missing);
    }

    private Plan plan(long id) {
        return placementPlans.findPlan(id).map(row -> new Plan(row.id(), row.stop(), row.revision(), row.status(), Mode.valueOf(row.mode())))
                .orElseThrow(PlacementService::missing);
    }

    private ObjectNode snapshot(Stop stop) {
        ObjectNode result = json.createObjectNode();
        result.put("voyageStopId", stop.id);
        result.put("voyageId", stop.voyage);
        result.put("vesselId", stop.vessel);
        result.set("vessel", camel(inputs.findVessel(stop.vessel)));
        result.set("decks", camelRows(inputs.findActiveDecks(stop.vessel)));
        var vehicles = result.putArray("vehicles");
        inputs.findVehicles(stop.voyage, stop.order).forEach(vehicles::add);
        return result;
    }

    private long insert(long actor, Stop stop, Mode mode, Long parent, Long job, Integer rank, List<Move> moves, JsonNode input) {
        long id = placementPlans.insertPlan(stop.id, stop.voyage, stop.vessel, parent, job, rank, mode.name(), input, actor);
        saveMoves(stop, id, moves, job == null);
        return id;
    }

    /** 중복 차량을 검사하고 변경된 위치를 기준으로 합계와 미배치 차량을 계산합니다. */
    private void saveMoves(Stop stop, long id, List<Move> moves, boolean manual) {
        Set<Long> seen = new HashSet<>();
        for (Move move : moves) {
            if (move == null || move.reservationVehicleId == null || move.deckId == null || move.xMm == null
                    || move.yMm == null || move.rotationDeg == null || !seen.add(move.reservationVehicleId)) {
                throw conflict("INVALID_PLACEMENT", "Each placement needs a position and a unique vehicle.");
            }
            int inserted = placementPlans.insertPlacement(id, stop.vessel, stop.voyage, stop.order,
                    move.reservationVehicleId, move.deckId, move.xMm, move.yMm, move.rotationDeg,
                    move.loadingOrder, move.unloadingOrder, move.isFixed, manual);
            if (inserted != 1) {
                throw conflict("INVALID_PLACEMENT_TARGET", "The vehicle or deck is outside the target scope, or a loaded vehicle was moved.");
            }
        }
        placementPlans.refreshTotals(id);
        placementPlans.deleteUnplaced(id);
        placementPlans.insertUnplaced(id, stop.voyage, stop.order);
    }

    private JsonNode validateAndSave(long actor, long id, int revision, boolean approve) {
        // FastAPI 대기 중에는 DB 잠금을 유지하지 않습니다. 저장 직전에 같은 입력인지 다시 확인합니다.
        var input = transaction.execute(status -> validationInput(actor, id, revision, approve));
        JsonNode validation = engine.request("validate", input);
        if (!validation.path("valid").isBoolean()) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "배치 검증 결과에 valid 값이 없습니다.");
        }
        return transaction.execute(status -> {
            requireSameInput(input, validationInput(actor, id, revision, approve));
            if (approve && !validation.path("valid").asBoolean()) {
                throw conflict("PLACEMENT_INVALID", "배치안이 검증을 통과하지 못했습니다.");
            }
            placementPlans.saveValidation(id, validation);
            if (!approve) return validation;
            placementPlans.supersedeApproved(plan(id).stop);
            placementPlans.approve(id, actor);
            return detail(id);
        });
    }

    private ObjectNode validationInput(long actor, long id, int revision, boolean approve) {
        var stop = writable(scopeForUpdate(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, revision);
        requireDraft(current);
        if (approve && current.mode == Mode.VIRTUAL) {
            throw conflict("VIRTUAL_PLACEMENT", "가상 배치안은 승인할 수 없습니다.");
        }
        if (placementPlans.hasMissingLoadedVehicles(id, stop.voyage, stop.order)) {
            throw conflict("LOADED_POSITION_CHANGED", "Retain all vehicles that remain on board at their recorded positions.");
        }
        if (placementPlans.hasStalePlacements(id, stop.order, current.mode != Mode.VIRTUAL)) {
            throw conflict("PLACEMENT_INPUT_CHANGED", "차량이나 갑판 조건이 변경되었습니다. 배치안을 다시 저장해 주세요.");
        }
        var input = recommendationInput(stop, current.mode);
        var draft = (ObjectNode) detail(id);
        draft.remove("validationResult");
        input.set("plan", draft);
        return input;
    }

    /** 실제 배치에는 계속 선적되는 차량과 현재 기항지의 접수·계근 완료 차량을 사용합니다. */
    private ObjectNode recommendationInput(Stop stop, Mode mode) {
        inputs.lockLayout(stop.vessel);
        var snapshot = snapshot(stop).put("executionMode", mode.name());
        if (mode == Mode.VIRTUAL) return snapshot;
        var eligible = json.createArrayNode();
        for (var vehicle : snapshot.path("vehicles")) {
            boolean staysOnBoard = "LOADED".equals(vehicle.path("status").asString());
            boolean readyAtThisStop = vehicle.path("boardingStopOrder").asInt() == stop.order
                    && "CHECKED_IN".equals(vehicle.path("status").asString())
                    && vehicle.path("actualWeightKg").isNumber()
                    && !"TEMP_EXIT".equals(vehicle.path("yardState").asString());
            if (vehicle.path("alightingStopOrder").asInt() > stop.order && (staysOnBoard || readyAtThisStop)) {
                eligible.add(vehicle);
            }
        }
        snapshot.set("vehicles", eligible);
        return snapshot;
    }

    private void requireSameInput(JsonNode expected, JsonNode current) {
        // 큐의 JSONB 역직렬화는 정수 노드의 비트 폭을 바꿀 수 있어 같은 JSON 형식으로 비교합니다.
        if (!json.readTree(expected.toString()).equals(json.readTree(current.toString()))) {
            throw conflict("PLACEMENT_INPUT_CHANGED", "배치 입력이 변경되었습니다. 최신 상태에서 다시 요청해 주세요.");
        }
    }

    private JsonNode detail(long id) {
        var result = camel(placementPlans.findDetailRow(id));
        result.set("placements", camelRows(placementPlans.findPlacements(id)));
        result.set("unplacedVehicles", camelRows(placementPlans.findUnplaced(id)));
        return result;
    }

    private JsonNode camelRows(List<JsonNode> rows) {
        var result = json.createArrayNode();
        rows.forEach(row -> result.add(camel(row)));
        return result;
    }

    private ObjectNode camel(JsonNode value) {
        var result = json.createObjectNode();
        for (var field : value.properties()) {
            StringBuilder key = new StringBuilder();
            for (String part : field.getKey().split("_")) {
                key.append(key.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            result.set(key.toString(), field.getValue());
        }
        return result;
    }

    private static Stop writable(Stop stop) {
        if (!stop.writable) {
            throw conflict("PLACEMENT_STOP_CLOSED", "Placement plans for a departed or closed stop cannot be changed.");
        }
        return stop;
    }

    private static void requireRevision(Plan plan, int expected) {
        if (plan.revision != expected) {
            throw conflict("STALE_PLACEMENT_REVISION", "Reload the current revision and retry.");
        }
    }

    private static void requireDraft(Plan plan) {
        if (!"DRAFT".equals(plan.status)) {
            throw conflict("PLACEMENT_NOT_DRAFT", "Only draft plans can be changed, validated or reviewed.");
        }
    }

    private static AdminRequestException conflict(String code, String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "PLACEMENT_NOT_FOUND", "Assigned placement resource not found.");
    }
}
