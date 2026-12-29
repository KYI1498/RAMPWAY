package com.project.rampway.placement.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.placement.admin.dto.PlacementJobResponse;
import com.project.rampway.placement.admin.dto.PlacementGenerationProgress;
import com.project.rampway.placement.admin.dto.UnplacedVehicleResponse;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.entity.VoyageSegment;

import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.math.BigDecimal;
import java.io.IOException;
import java.nio.file.Files;
import com.project.rampway.stowage.v74.PlacementDiagnosticFiles;

// 배치 초안·추천·수정·검증·승인을 처리하고 저장 직전에 권한·입력·수정 버전을 재확인한다.
@Service
@Transactional(readOnly = true)
public class PlacementService {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(PlacementService.class);
    private final ObjectMapper json;
    private final MemberRepository members;
    private final PlacementPlanService placementPlans;
    private final PlacementJobService jobs;
    private final PlacementInputService inputs;
    private final com.project.rampway.reservations.service.ReservationSpacePolicy reservationSpacePolicy;
    private final UnplacedVehicleService unplacedVehicles;
    private final PlacementEngineClient engine;
    private final com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard;
    private final Validator validator;
    private final boolean queueEnabled;
    private final TransactionTemplate transaction;

    PlacementService(
            ObjectMapper json,
            MemberRepository members,
            PlacementPlanService placementPlans,
            UnplacedVehicleService unplacedVehicles,
            PlacementJobService jobs,
            PlacementInputService inputs,
            com.project.rampway.reservations.service.ReservationSpacePolicy reservationSpacePolicy,
            PlacementEngineClient engine,
            com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard,
            Validator validator,
            PlatformTransactionManager transactionManager,
            @Value("${rampway.placement.queue-enabled:false}") boolean queueEnabled) {
        this.json = json;
        this.members = members;
        this.placementPlans = placementPlans;
        this.jobs = jobs;
        this.inputs = inputs;
        this.reservationSpacePolicy = reservationSpacePolicy;
        this.unplacedVehicles = unplacedVehicles;
        this.engine = engine;
        this.modeGuard = modeGuard;
        this.validator = validator;
        this.queueEnabled = queueEnabled;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    public enum Mode {
        FINAL,
        VIRTUAL,
        REARRANGEMENT
    }

    public record Move(
            @NotNull @Positive Long reservationVehicleId,
            @NotNull @Positive Long deckId,
            @NotNull @PositiveOrZero BigDecimal xMm,
            @NotNull @PositiveOrZero BigDecimal yMm,
            Integer rotationDeg,
            boolean isFixed,
            @Positive Integer loadingOrder,
            @Positive Integer unloadingOrder) {}

    public record Draft(
            @NotNull @Positive Long voyageStopId,
            @NotNull Mode executionMode,
            @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}

    public record Revision(
            @Positive int revision,
            @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}

    public record Decision(@Positive int revision, @Size(max = 500) String reason) {}

    private record Stop(long id, long voyage, long vessel, int order, boolean writable) {}

    private record Plan(long id, long stop, int revision, String status, Mode mode) {}

    // 담당 선박의 제원·활성 갑판·예약 차량을 배치 입력으로 조회한다.
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public com.project.rampway.placement.admin.dto.PlacementDtos.WhitelistSpaceStatus whitelistSpaceStatus(long actor, long stopId) {
        Stop stop = scope(actor, stopId);
        return reservationSpacePolicy.whitelistSpaceStatus(stop.voyage(), stop.id());
    }

    // 고객 미리보기의 입력은 서버가 같은 항차에서 구성한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public ObjectNode previewSnapshot(long voyage, long stop) {
        var scope = inputs.previewStop(voyage, stop);
        var result = snapshot(new Stop(scope.id(), scope.voyage(), scope.vessel(), scope.order(), false))
                .put("executionMode", "VIRTUAL");
        // 가상 계산은 앞선 기항지에서 들어오고 나가는 차량도 포함한 전체 항차를 사용한다.
        var manifest = json.createArrayNode();
        inputs.findVehicles(voyage, 0).forEach(manifest::add);
        result.set("vehicles", manifest);
        result.set("fullManifest", manifest.deepCopy());
        inputs.attachVirtualContract(result.path("decks"), result.path("vehicles"), result.path("fullManifest"));
        return result;
    }

    // Both single and batch previews use the same vehicle snapshot contract.
    public static ObjectNode appendPreviewVehicle(tools.jackson.databind.node.ArrayNode rows, long id, Long modelId,
            com.project.rampway.reservations.entity.ReservationVehicle.Specifications specs, int boardingOrder, int alightingOrder) {
        return rows.addObject().put("id", id).put("vehicleModelId", modelId).put("vehicleType", specs.vehicleType())
                .put("lengthMm", specs.lengthMm()).put("widthMm", specs.widthMm()).put("heightMm", specs.heightMm())
                .put("weightKg", specs.weightKg()).put("status", "RESERVED")
                .put("boardingStopOrder", boardingOrder).put("alightingStopOrder", alightingOrder);
    }

    public void attachPreviewContract(ObjectNode snapshot) {
        inputs.attachVirtualContract(snapshot.path("decks"), snapshot.path("vehicles"), snapshot.path("fullManifest"));
    }

    public JsonNode input(long actor, long stopId) {
        return snapshot(scope(actor, stopId));
    }

    // 같은 읽기 스냅샷에서 계획 좌표와 실제 기록 좌표를 구분하여 배치 화면을 구성한다.
    @Transactional(
            readOnly = true,
            isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public JsonNode scene(long actor, long stopId, Long planId) {
        var stop = scope(actor, stopId);
        var scene = snapshot(stop);
        Integer lastBookedOrder = inputs.lastBookedStopOrder(stop.voyage);
        if (lastBookedOrder == null) scene.putNull("lastBookedStopOrder");
        else scene.put("lastBookedStopOrder", lastBookedOrder);
        inputs.attachVisualModelKeys(scene.path("vehicles"));
        inputs.attachServiceDisplayModels(scene.path("vehicles"));
        scene.put("rampState", inputs.rampState(stopId));
        scene.put("rampFinalized", inputs.rampFinalized(stopId));
        var coordinates = scene.putObject("coordinateSystem");
        coordinates
                .put("reference", "DECK_LOCAL")
                .put("lengthUnit", "mm")
                .put("rotationUnit", "deg")
                .put("minRotationDeg", 0)
                .put("maxRotationDeg", 0);

        Long selected = planId;
        if (selected == null) {
            selected = placementPlans.findPageByStopId(stopId, 0, 100).stream()
                    .filter(p -> "DRAFT".equals(p.path("status").asString())
                            || "APPROVED".equals(p.path("status").asString()))
                    .map(p -> p.path("id").asLong()).findFirst().orElse(null);
        }
        var positions = new java.util.HashMap<Long, JsonNode>();
        if (selected != null) {
            var plan =
                    placementPlans
                            .findPlan(selected)
                            .filter(candidate -> candidate.stop() == stopId)
                            .orElseThrow(
                                    () ->
                                            new AdminRequestException(
                                                    HttpStatus.NOT_FOUND,
                                                    "PLACEMENT_NOT_FOUND",
                                                    "해당 기항지의 배치안을 찾을 수 없습니다."));
            scene.putObject("plan")
                    .put("id", selected)
                    .put("status", plan.status())
                    .put("revision", plan.revision())
                    .put("executionMode", plan.mode());
            var stored = placementPlans.findDetailRow(selected);
            // 장면과 상세를 한 응답으로 전달해 같은 배치안을 다시 조회하지 않도록 한다.
            var detail = camel(stored);
            detail.set("placements", camelRows(placementPlans.findPlacements(selected)));
            detail.set("unplacedVehicles", camelRows(placementPlans.findUnplaced(selected)));
            scene.set("planDetail", detail);
            var validation = stored.path("validationResult");
            var proof = validation.path("routeProof");
            if (proof.isObject()) {
                boolean currentProof = stored.path("inputSnapshot").isObject()
                        && inputFingerprint(stored.path("inputSnapshot"))
                                .equals(inputFingerprint(recommendationInput(stop, Mode.valueOf(plan.mode()), false)))
                        && proof.path("planId").asLong(-1) == selected
                        && proof.path("planRevision").asInt(-1) == plan.revision();
                var scenePlan = (ObjectNode) scene.path("plan");
                scenePlan.set("routeProof", proof.deepCopy());
                scenePlan.put("routeProofCurrent", currentProof);
                scenePlan.put("routeProofStaleReason", currentProof ? "" : "PLACEMENT_INPUT_CHANGED");
                scenePlan.put("physicalRampStatus", proof.path("physicalRampStatus").asString("UNVERIFIED"));
                scenePlan.put("animationEligible", currentProof && proof.path("animationEligible").asBoolean(false));
                // 가상 경로 재생은 물리 램프 검증 상태와 별도로 표시한다.
                scenePlan.put("virtualPlaybackEligible", currentProof
                        && PlacementValidationPolicy.canApproveVirtualPlan(validation));
            }
            for (var placement : detail.path("placements")) {
                var position = json.createObjectNode();
                position.set("deckId", placement.get("vesselDeckId"));
                position.set("xMm", placement.get("xMm"));
                position.set("yMm", placement.get("yMm"));
                position.put("rotationDeg", 0);
                position.set("loadingOrder", placement.get("loadingOrder"));
                position.set("unloadingOrder", placement.get("unloadingOrder"));
                positions.put(placement.path("reservationVehicleId").asLong(), position);
            }
        } else {
            scene.putNull("plan");
        }
        // Resolve actual onboard positions independently of the selected draft.
        var visitedStops = new java.util.ArrayList<Long>();
        for (var visit : scene.path("route"))
            if (visit.path("stopOrder").asInt() <= stop.order)
                visitedStops.add(visit.path("id").asLong());
        var approved = placementPlans.approvedPositions(stop.voyage, visitedStops);
        var actualUnloadingPositions = new java.util.HashMap<Long, JsonNode>();
        for (var entry : scene.path("vehicles")) {
            if ("LOADED".equals(entry.path("status").asString())
                    && entry.path("alightingStopOrder").asInt(-1) == stop.order
                    && entry.path("actualPosition").isObject())
                actualUnloadingPositions.put(entry.path("id").asLong(), entry.path("actualPosition"));
        }
        var unloadSources = placementPlans.approvedUnloadSources(stop.voyage, visitedStops, stopId, actualUnloadingPositions);
        var vehicles = json.createArrayNode();
        for (var entry : scene.path("vehicles")) {
            if (entry.path("boardingStopOrder").asInt() > stop.order) continue;
            var vehicle = (ObjectNode) entry;
            var position = positions.get(vehicle.path("id").asLong());
            vehicle.set("plannedPosition", position);
            var unloadSource = unloadSources.get(vehicle.path("id").asLong());
            if (unloadSource != null) {
                int order = unloadSource.event().path("actionOrder").asInt(-1);
                if (order <= 0 && unloadSource.position().getUnloadingOrder() != null)
                    order = unloadSource.position().getUnloadingOrder();
                if (order > 0) vehicle.put("liveUnloadingOrder", order);
            }
            if ("LOADED".equals(vehicle.path("status").asString())) {
                var recorded = vehicle.path("actualPosition");
                var confirmed = approved.get(vehicle.path("id").asLong());
                if (matchesApprovedPosition(recorded, confirmed)) {
                    var onboard = vehicle.putObject("onboardPosition");
                    onboard.put("deckId", confirmed.getVesselDeckId());
                    onboard.put("xMm", confirmed.getXMm());
                    onboard.put("yMm", confirmed.getYMm());
                    onboard.put("rotationDeg", confirmed.getRotationDeg());
                    onboard.put("loadingOrder", confirmed.getLoadingOrder());
                    onboard.put("unloadingOrder", confirmed.getUnloadingOrder());
                    vehicle.put("onboardPositionVerified", true);
                } else {
                    vehicle.put("onboardPositionVerified", false);
                }
            }
            vehicles.add(vehicle);
        }
        scene.set("vehicles", vehicles);
        return scene;
    }

    static boolean matchesApprovedPosition(
            JsonNode actual, com.project.rampway.placement.entity.VehiclePlacement approved) {
        return approved != null && actual != null
                && actual.path("deckId").isIntegralNumber()
                && actual.path("deckId").asLong() == approved.getVesselDeckId()
                && actual.path("xMm").isNumber() && actual.path("yMm").isNumber()
                && approved.getXMm() != null && approved.getYMm() != null
                && actual.path("xMm").decimalValue().compareTo(approved.getXMm()) == 0
                && actual.path("yMm").decimalValue().compareTo(approved.getYMm()) == 0
                && actual.path("rotationDeg").isIntegralNumber()
                && actual.path("rotationDeg").asInt() == approved.getRotationDeg();
    }

    // 담당 기항지의 배치안을 버전 순서로 조회한다.
    public AdminPage<JsonNode> list(long actor, long stopId, int page, int size) {
        scope(actor, stopId);
        long total = placementPlans.countByStopId(stopId);
        var content =
                placementPlans.findPageByStopId(stopId, page, size).stream()
                        .<JsonNode>map(this::camel)
                        .toList();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    // 담당 범위를 확인해 배치안·좌표·미배치 사유를 함께 조회한다.
    public JsonNode detail(long actor, long id) {
        scope(actor, plan(id).stop);
        return detail(id);
    }

    // 담당 배치안의 미배치 차량과 사유를 조회한다.
    public List<UnplacedVehicleResponse> unplaced(long actor, long id) {
        scope(actor, plan(id).stop);
        return unplacedVehicles.findByPlanId(id);
    }

    // 수동 배치의 차량·갑판·좌표를 검증해 새 버전 초안을 저장한다.
    @Transactional
    public JsonNode create(long actor, Draft request) {
        var stop = writable(scopeForUpdate(actor, request.voyageStopId));
        inputs.lockLayout(stop.vessel);
        return detail(
                insert(
                        actor,
                        stop,
                        request.executionMode,
                        null,
                        null,
                        null,
                        request.placements,
                        snapshot(stop)));
    }

    // 현재 revision을 검사해 초안 배치를 교체한다.
    // revision을 올리고 이전 검증 결과를 무효화한다.
    @Transactional
    public JsonNode change(long actor, long id, Revision request, boolean newVersion) {
        var stop = writable(scopeForUpdate(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, request.revision);
        boolean approvedCopy = newVersion && "APPROVED".equals(current.status)
                && "CLOSED".equals(inputs.rampState(stop.id)) && current.mode != Mode.VIRTUAL;
        if (!approvedCopy) requireDraft(current);
        inputs.lockLayout(stop.vessel);
        var originalIds = new HashSet<Long>();
        for (var row : detail(id).path("placements"))
            originalIds.add(row.path("reservationVehicleId").asLong(-1));
        var submittedIds = new HashSet<Long>();
        for (var move : request.placements)
            if (move != null && move.reservationVehicleId != null) submittedIds.add(move.reservationVehicleId);
        if (!originalIds.equals(submittedIds) || submittedIds.size() != request.placements.size())
            throw conflict("PLACEMENT_SET_CHANGED", "Manual edits must retain the original placed vehicles.");
        // Validate the submitted coordinates before creating or replacing any placement rows.
        ObjectNode input = recommendationInput(stop, current.mode);
        ObjectNode draft = input.putObject("plan");
        var rows = draft.putArray("placements");
        for (var move : request.placements) {
            if (move == null || move.rotationDeg == null || move.rotationDeg != 0)
                throw conflict("UNSUPPORTED_ROTATION", "Only zero-degree rotation is supported.");
            var row = rows.addObject();
            row.put("reservationVehicleId", move.reservationVehicleId);
            row.put("vesselDeckId", move.deckId);
            row.put("xMm", move.xMm);
            row.put("yMm", move.yMm);
            row.put("rotationDeg", move.rotationDeg);
            row.put("isFixed", move.isFixed);
            row.put("loadingOrder", move.loadingOrder);
        }
        JsonNode verdict = engine.request("validate-manual", input);
        if (!verdict.path("valid").asBoolean(false))
            throw conflict("PLACEMENT_INVALID", "Manual placement failed safety validation: "
                    + verdict.path("reason").asString("UNKNOWN"));
        if (newVersion) {
            long revision = insert(
                            actor,
                            stop,
                            current.mode,
                            id,
                            null,
                            null,
                            request.placements,
                            snapshot(stop));
            placementPlans.saveValidation(revision, unverifiedPlanValidation(verdict, revision));
            return detail(revision);
        }
        placementPlans.deletePlacements(id);
        saveMoves(stop, id, request.placements, true);
        placementPlans.advanceRevision(id);
        placementPlans.saveValidation(id, unverifiedPlanValidation(verdict, id));
        return detail(id);
    }

    // 검증 입력을 읽은 뒤 DB 트랜잭션 밖에서 AI를 호출하고 최신 revision에만 결과를 반영한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode validate(long actor, long id, int revision) {
        return validateAndSave(actor, id, revision, false);
    }

    // 가상 배치 승인과 오래된 입력을 차단하고 검증된 초안을 승인하거나 사유와 함께 반려한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode decide(long actor, long id, Decision request, boolean approve) {
        if (approve) {
            return validateAndSave(actor, id, request.revision, true);
        }
        return transaction.execute(
                status -> {
                    writable(scopeForUpdate(actor, plan(id).stop));
                    var current = plan(id);
                    requireRevision(current, request.revision);
                    requireDraft(current);
                    if (request.reason == null || request.reason.isBlank()) {
                        throw new AdminRequestException(
                                HttpStatus.BAD_REQUEST,
                                "REJECTION_REASON_REQUIRED",
                                "반려 사유를 입력해 주세요.");
                    }
                    placementPlans.reject(current.id, actor, request.reason.strip());
                    return detail(current.id);
                });
    }

    // 최신 입력으로 AI 추천을 요청하고 저장 시 입력이 그대로인지 재검사한다.
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JsonNode recommend(long actor, long stopId, Mode mode) {
        var work = transaction.execute(status -> {
            var stop = writable(scopeForUpdate(actor, stopId));
            if ((mode == Mode.FINAL || mode == Mode.REARRANGEMENT)
                    && jobs.findActiveForStop(stopId).isPresent()) {
                throw conflict("PLACEMENT_GENERATION_CONFLICT",
                        "같은 기항지의 배치 작업이 진행 중입니다. 작업 상태를 조회해 주세요.");
            }
            var input = recommendationInput(stop, mode);
            requireReadyVehicles(input, mode);
            long id = jobs.insertRunning(stop.id, stop.voyage, actor, input, mode.name());
            return new PlacementJobService.QueuedJob(id, actor, stopId, mode.name(), input);
        });
        try {
            var result = engine.request("recommend", work.input()).path("candidates");
            return transaction.execute(status -> {
                finishQueued(actor, stopId, mode, work.id(), work.input(), result);
                if (!"SUCCEEDED".equals(jobRow(work.id()).path("status").asString())) {
                    throw conflict("PLACEMENT_JOB_FINISHED", "배치 작업이 취소되었거나 종료되었습니다.");
                }
                return jobResult(work.id());
            });
        } catch (AdminRequestException failure) {
            jobs.rememberFailure(work.id(), failure.properties());
            jobs.failRunning(work.id(), failure.code());
            if ("NO_VALID_PLAN_FOUND".equals(failure.code())) {
                try {
                    LOGGER.info("Placement failure diagnostic saved to {}", PlacementDiagnosticFiles.write(json, work.input(), mode.name()));
                } catch (IOException writeFailure) {
                    LOGGER.warn("Could not write placement failure diagnostic", writeFailure);
                }
            }
            throw failure;
        } catch (RuntimeException failure) {
            jobs.failRunning(work.id(), "PLACEMENT_JOB_FAILED");
            throw failure;
        }
    }

    /** Capture and replay the current request without inserting a job or plan. */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public JsonNode diagnose(long actor, long stopId, Mode mode) {
        var stop = writable(scope(actor, stopId));
        var input = recommendationInput(stop, mode, false);
        try {
            var file = PlacementDiagnosticFiles.write(json, input, mode.name());
            // Replay the exact serialized, privacy-filtered input that is retained on disk.
            var saved = json.readTree(Files.readString(file));
            var report = engine.diagnose(saved.path("input"));
            var response = json.createObjectNode();
            for (String key : Set.of("schemaVersion", "capturedAt", "requestedMode", "executionMode", "voyageId", "stopId"))
                response.set(key, saved.path(key));
            response.put("file", file.toString());
            response.set("comparison", report);
            return response;
        } catch (IOException failure) {
            throw new IllegalStateException("배치 진단 파일을 저장하거나 읽을 수 없습니다.", failure);
        }
    }

    // 요청 관리자와 배치 입력 스냅샷을 QUEUED 작업에 저장한다.
    @Transactional
    public JsonNode enqueue(long actor, long stopId, Mode mode) {
        if (!queueEnabled) {
            throw new AdminRequestException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PLACEMENT_QUEUE_DISABLED",
                    "Enable the placement worker before using asynchronous jobs.");
        }
        var stop = writable(scopeForUpdate(actor, stopId));
        ObjectNode input = recommendationInput(stop, mode);
        requireReadyVehicles(input, mode);
        // scopeForUpdate locks the stop row for this transaction, including across managers.
        // FINAL and REARRANGEMENT share the same physical stop and cannot run together.
        if (mode == Mode.FINAL || mode == Mode.REARRANGEMENT) {
            var activeId = jobs.findActiveForStop(stopId);
            if (activeId.isPresent()) {
                var active = jobRow(activeId.get());
                if (mode.name().equals(active.path("executionMode").asString())
                        && inputFingerprint(input).equals(inputFingerprint(active.path("inputSnapshot")))) {
                    return active;
                }
                throw conflict("PLACEMENT_GENERATION_CONFLICT",
                        "같은 기항지에서 다른 조건의 배치 작업이 진행 중입니다. 완료 후 다시 요청해 주세요.");
            }
        }
        long job = jobs.insertQueued(stop.id, stop.voyage, actor, input, mode.name());
        return jobRow(job);
    }

    // 담당 QUEUED·RUNNING 작업만 취소한다.
    // 취소 작업의 결과는 승인할 수 없다.
    @Transactional
    public JsonNode cancel(long actor, long id) {
        scopeForUpdate(actor, jobStop(id));
        int changed = jobs.cancelPending(id);
        var job = jobRow(id);
        if (changed == 0 && !"CANCELLED".equals(job.path("status").asString())) {
            throw conflict(
                    "PLACEMENT_JOB_FINISHED", "Only queued or running jobs can be cancelled.");
        }
        return job;
    }

    // 작업 상태·권한·입력 일치를 재검사한 뒤 추천 후보를 저장하고 작업을 완료한다.
    @Transactional
    public void finishQueued(
            long actor, long stopId, Mode mode, long job, JsonNode input, JsonNode candidates) {
        var stop = writable(scopeForUpdate(actor, stopId));
        String status = jobs.statusForUpdate(job);
        if (!"RUNNING".equals(status)) {
            return;
        }
        var segment = lockReleaseSegment(stop, mode);
        requireSameInput(input, recommendationInput(stop, mode));
        storeCandidates(actor, stop, mode, job, input, candidates);
        releaseAfterSave(segment, actor, candidates);
        refreshSavedRevisions(stop.voyage, job, input, segment);
        jobs.markSucceeded(job);
    }

    // 신규 FINAL 추천 저장만 현재 출항 구간과 예약 쓰기를 직렬화한다.
    private VoyageSegment lockReleaseSegment(Stop stop, Mode mode) {
        if (mode != Mode.FINAL) return null;
        inputs.lockVoyageSegments(stop.voyage);
        return inputs.lockCurrentStopSegment(stop.voyage, stop.order)
                .orElseThrow(() -> conflict("DEPARTURE_SEGMENT_NOT_FOUND",
                        "현재 기항지의 출항 구간을 찾을 수 없습니다."));
    }

    // 해제 트리거가 증가시킨 revision을 새 초안의 승인 계약에 반영한다.
    private void refreshSavedRevisions(long voyage, long job, JsonNode input, VoyageSegment segment) {
        if (segment == null) return;
        inputs.flushSegments();
        var saved = (ObjectNode) input.deepCopy();
        inputs.attachSegmentRevisions(saved, voyage);
        for (long plan : placementPlans.findCandidateIds(job))
            placementPlans.updateInputSnapshot(plan, saved);
    }

    // 자동 마감 작업은 관리자 권한을 사칭하지 않고 저장된 시스템 요청만 처리한다.
    @Transactional
    public JsonNode prepareSystem(PlacementJobService.QueuedJob job) {
        long voyage = job.input().path("voyageId").asLong(0);
        // 초기 요청에는 항차 ID가 없으므로 기항지에서 항차를 조회한다.
        if (voyage == 0) voyage = inputs.voyageForStop(job.stop());
        Stop stop = systemStop(job.id(), job.stop(), voyage);
        var input = recommendationInput(stop, Mode.FINAL);
        requireReadyVehicles(input, Mode.FINAL);
        jobs.saveSystemInput(job.id(), input);
        return input;
    }

    @Transactional
    public void finishSystem(PlacementJobService.QueuedJob job, JsonNode input, JsonNode candidates) {
        long voyage = input.path("voyageId").asLong();
        Stop stop = systemStop(job.id(), job.stop(), voyage);
        requireSameInput(input, recommendationInput(stop, Mode.FINAL));
        storeCandidates(null, stop, Mode.FINAL, job.id(), input, candidates);
        // 시스템 초안 생성은 현장 관리자의 보호 공간 해제 권한을 사용하지 않는다.
        refreshSavedRevisions(voyage, job.id(), input, lockReleaseSegment(stop, Mode.FINAL));
        jobs.markSucceeded(job.id());
    }

    private Stop systemStop(long job, long stopId, long voyage) {
        // 관리자 작업과 동일하게 기항지 잠금을 먼저 확보해 잠금 순서를 맞춘다.
        var scope = inputs.findSystemStop(stopId, voyage).orElseThrow(() ->
                conflict("PLACEMENT_STOP_CLOSED", "자동 배치 대상 항차가 유효하지 않습니다."));
        if (!jobs.isRunningSystemJob(job, stopId, voyage))
            throw conflict("INVALID_SYSTEM_PLACEMENT_JOB", "시스템 배치 요청을 확인할 수 없습니다.");
        return writable(new Stop(scope.id(), scope.voyage(), scope.vessel(), scope.order(), scope.writable()));
    }

    // 후보 저장이 끝난 동일 트랜잭션에서 실제 배치가 있는 경우에만 해제한다.
    private void releaseAfterSave(VoyageSegment segment, long actor, JsonNode candidates) {
        if (segment == null) return;
        boolean hasPlacements = false;
        for (var candidate : candidates) {
            if (candidate.path("placements").isArray() && !candidate.path("placements").isEmpty()) {
                hasPlacements = true;
                break;
            }
        }
        if (hasPlacements) {
            segment.recordWhitelistRelease(
                    java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS),
                    actor, "현장 접수 차량 입력 확정 및 배치 계획 생성 성공");
        }
    }

    // AI 후보의 형식과 차량·갑판 범위를 검사한 뒤 우선순위별 배치 버전으로 저장한다.
    private void storeCandidates(
            Long actor, Stop stop, Mode mode, long job, JsonNode input, JsonNode result) {
        if (!result.isArray() || result.isEmpty() || result.size() > 3) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "Expected between one and three placement candidates.");
        }
        for (int index = 0; index < result.size(); index++) {
            var placements = result.get(index).path("placements");
            if (!placements.isArray() || placements.size() > 500) {
                throw new AdminRequestException(
                        HttpStatus.BAD_GATEWAY,
                        "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "A candidate must include a placements array.");
            }
            List<Move> moves;
            try {
                moves = json.readerForListOf(Move.class).readValue(placements);
            } catch (tools.jackson.core.JacksonException exception) {
                throw new AdminRequestException(
                        HttpStatus.BAD_GATEWAY,
                        "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned malformed vehicle placements.");
            }
            if (moves.stream()
                    .anyMatch(move -> move == null || !validator.validate(move).isEmpty())) {
                throw new AdminRequestException(
                        HttpStatus.BAD_GATEWAY,
                        "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned out-of-range or missing placement fields.");
            }
            long planId = insert(actor, stop, mode, null, job, index + 1, moves, input);
            JsonNode proof = result.get(index).path("routeProof");
            if (proof.isObject()) {
                ObjectNode envelope = json.createObjectNode();
                // 추천 후보에 검증 결과가 없으면 통과로 추정하지 않는다.
                envelope.put("valid", result.get(index).path("valid").asBoolean(false));
                PlacementValidationPolicy.applyVirtualResult(envelope);
                envelope.put("algorithmVersion", "V7.4");
                if (!result.get(index).path("valid").isBoolean())
                    envelope.put("reason", "VALIDATION_REQUIRED");
                else if (!result.get(index).path("valid").asBoolean())
                    envelope.put("reason", result.get(index).path("reason").asString("VALIDATION_FAILED"));
                envelope.set("routeProof", bindRouteProof(proof, planId, plan(planId).revision(), input));
                placementPlans.saveValidation(planId, envelope);
            }
            storeUnplacedReasons(planId, result.get(index).path("unplacedVehicles"));
        }
    }

    // 계획에서 빠진 차량에만 AI 사유를 연결하고 알 수 없는 차량 ID나 잘못된 결과는 거절한다.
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
            if (!vehicleId.isIntegralNumber()
                    || !vehicleId.canConvertToLong()
                    || vehicleId.asLong() <= 0
                    || !seen.add(vehicleId.asLong())
                    || !reason.matches("[A-Z0-9_]{1,50}")
                    || !(details.isMissingNode() || details.isNull() || details.isObject())) {
                throw invalidUnplacedResult();
            }
            if (placementPlans.recordEngineUnplacedReason(
                            planId,
                            vehicleId.asLong(),
                            reason,
                            details.isObject() ? details : json.createObjectNode())
                    != 1) {
                throw invalidUnplacedResult();
            }
        }
    }

    private AdminRequestException invalidUnplacedResult() {
        return new AdminRequestException(
                HttpStatus.BAD_GATEWAY,
                "INVALID_PLACEMENT_ENGINE_RESPONSE",
                "배치 엔진의 미배치 차량 또는 사유가 올바르지 않습니다.");
    }

    // 담당 범위의 AI 작업 진행 상태를 조회한다.
    public PlacementJobResponse jobStatus(long actor, long id) {
        scope(actor, jobStop(id));
        return json.treeToValue(jobRow(id), PlacementJobResponse.class);
    }

    public java.util.Optional<PlacementGenerationProgress> activeGeneration(long actor, long stop) {
        scope(actor, stop);
        return jobs.findActiveForStop(stop)
                .map(id -> PlacementGenerationProgress.from(jobStatus(actor, id)));
    }

    // 담당 범위의 AI 작업 결과와 추천 후보를 조회한다.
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
        var result = findScope(actor, stop, true);
        // 시연은 읽기 전용 가상 재생으로만 실행한다.
        modeGuard.requireOperational(actor, result.voyage());
        return result;
    }

    private Stop findScope(long actor, long stop, boolean lockForUpdate) {
        var member = lockForUpdate ? members.lockById(actor) : members.findById(actor);
        if (member.filter(
                        value ->
                                "ACTIVE".equals(value.getStatus())
                                        && value.getRole() == AdminRole.VESSEL_MANAGER.toMemberRole())
                .isEmpty()) {
            throw new AdminRequestException(
                    HttpStatus.FORBIDDEN, "PLACEMENT_FORBIDDEN", "Vessel manager access required.");
        }
        return inputs.findAssignedStop(actor, stop, lockForUpdate)
                .map(
                        value ->
                                new Stop(
                                        value.id(),
                                        value.voyage(),
                                        value.vessel(),
                                        value.order(),
                                        value.writable()))
                .orElseThrow(PlacementService::missing);
    }

    private Plan plan(long id) {
        return placementPlans
                .findPlan(id)
                .map(
                        row ->
                                new Plan(
                                        row.id(),
                                        row.stop(),
                                        row.revision(),
                                        row.status(),
                                        Mode.valueOf(row.mode())))
                .orElseThrow(PlacementService::missing);
    }

    private ObjectNode snapshot(Stop stop) {
        ObjectNode result = json.createObjectNode();
        result.put("voyageStopId", stop.id);
        result.put("voyageId", stop.voyage);
        result.put("vesselId", stop.vessel);
        result.put("currentStopOrder", stop.order);
        inputs.attachSegmentRevisions(result, stop.voyage);
        var route = result.putArray("route");
        inputs.findRoute(stop.voyage).forEach(route::add);
        result.set("vessel", camel(inputs.findVessel(stop.vessel)));
        result.set("decks", camelRows(inputs.findActiveDecks(stop.vessel)));
        var vehicles = result.putArray("vehicles");
        inputs.findVehicles(stop.voyage, stop.order).forEach(vehicles::add);
        result.set("fullManifest", vehicles.deepCopy());
        inputs.attachVirtualContract(result.path("decks"), vehicles, result.path("fullManifest"));
        return result;
    }

    private long insert(
            Long actor,
            Stop stop,
            Mode mode,
            Long parent,
            Long job,
            Integer rank,
            List<Move> moves,
            JsonNode input) {
        // 모든 저장 경로에서 DB의 최신 구간 revision을 스냅샷에 기록한다.
        var savedInput = (ObjectNode) input.deepCopy();
        inputs.attachSegmentRevisions(savedInput, stop.voyage);
        if (mode == Mode.FINAL && savedInput.path("segmentRevisions").isEmpty()) {
            throw conflict("DEPARTURE_SEGMENT_NOT_FOUND", "출항 구간 revision을 확인할 수 없습니다.");
        }
        long id =
                placementPlans.insertPlan(
                        stop.id,
                        stop.voyage,
                        stop.vessel,
                        parent,
                        job,
                        rank,
                        mode.name(),
                        savedInput,
                        actor);
        saveMoves(stop, id, moves, job == null);
        return id;
    }

    private ObjectNode bindRouteProof(JsonNode proof, long planId, int revision, JsonNode input) {
        ObjectNode bound = (ObjectNode) proof.deepCopy();
        bound.put("planId", planId).put("planRevision", revision)
                .put("inputSnapshotHash", inputFingerprint(input))
                .put("proofCurrent", true)
                .put("physicalRampStatus", "UNVERIFIED")
                .put("animationEligible", false);
        return bound;
    }

    private ObjectNode unverifiedPlanValidation(JsonNode result, long planId) {
        ObjectNode current = (ObjectNode) result.deepCopy();
        var stored = placementPlans.findDetailRow(planId);
        var currentPlan = plan(planId);
        if (current.path("routeProof").isObject()) {
            current.set("routeProof", bindRouteProof(current.path("routeProof"), planId,
                    currentPlan.revision(), stored.path("inputSnapshot")));
        }
        // 저장된 계획 조회도 가상 검증과 물리 검증을 구분한다.
        if (!"VERIFIED".equals(current.path("physicalRampStatus").asString()))
            PlacementValidationPolicy.applyVirtualResult(current);
        return current;
    }

    private String inputFingerprint(JsonNode input) {
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(canonicalJson(input).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    private String canonicalJson(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) return "null";
        if (node.isObject()) {
            var fields = new java.util.TreeMap<String, JsonNode>();
            node.properties().forEach(field -> fields.put(field.getKey(), field.getValue()));
            return fields.entrySet().stream()
                    .map(entry -> quoteJson(entry.getKey()) + ":" + canonicalJson(entry.getValue()))
                    .collect(java.util.stream.Collectors.joining(",", "{", "}"));
        }
        if (node.isArray()) {
            var values = new java.util.ArrayList<String>();
            node.forEach(value -> values.add(canonicalJson(value)));
            return String.join(",", values).transform(value -> "[" + value + "]");
        }
        if (node.isNumber()) return node.decimalValue().stripTrailingZeros().toPlainString();
        if (node.isBoolean()) return node.asBoolean() ? "true" : "false";
        return quoteJson(node.asString());
    }

    private String quoteJson(String value) {
        String encoded = json.createArrayNode().add(value).toString();
        return encoded.substring(1, encoded.length() - 1);
    }

    // 중복 차량을 검사하고 변경된 위치를 기준으로 합계와 미배치 차량을 계산합니다.
    private void saveMoves(Stop stop, long id, List<Move> moves, boolean manual) {
        Set<Long> seen = new HashSet<>();
        for (Move move : moves) {
            if (move == null
                    || move.reservationVehicleId == null
                    || move.deckId == null
                    || move.xMm == null
                    || move.yMm == null
                    || !seen.add(move.reservationVehicleId)) {
                throw conflict(
                        "INVALID_PLACEMENT",
                        "Each placement needs a position and a unique vehicle.");
            }
            int inserted =
                    placementPlans.insertPlacement(
                            id,
                            stop.vessel,
                            stop.voyage,
                            stop.order,
                            move.reservationVehicleId,
                            move.deckId,
                            move.xMm,
                            move.yMm,
                            move.loadingOrder,
                            move.unloadingOrder,
                            move.isFixed,
                            manual);
            if (inserted != 1) {
                throw conflict(
                        "INVALID_PLACEMENT_TARGET",
                        "The vehicle or deck is outside the target scope, or a loaded vehicle was"
                                + " moved.");
            }
        }
        placementPlans.refreshTotals(id);
        placementPlans.deleteUnplaced(id);
        placementPlans.insertUnplaced(id, stop.voyage, stop.order);
    }

    private JsonNode validateAndSave(long actor, long id, int revision, boolean approve) {
        // AI 응답 대기 중에는 DB 잠금을 유지하지 않고 저장 직전에 같은 입력인지 다시 확인한다.
        var input = transaction.execute(status -> validationInput(actor, id, revision, approve));
        if (input.path("plan").path("placements").isEmpty()) {
            // 빈 배치안은 AI 검증에 보내지 않고 현재 항차의 준비 상태를 함께 알려준다.
            throw emptyPlacement(input, id);
        }
        boolean manual = false;
        for (var row : input.path("plan").path("placements"))
            manual |= row.path("isManuallyModified").asBoolean(false);
        JsonNode validation = engine.request(manual ? "validate-manual" : "validate", input);
        if (!validation.path("valid").isBoolean()) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "배치 검증 결과에 valid 값이 없습니다.");
        }
        var currentValidation = validation.deepCopy();
        if (currentValidation instanceof ObjectNode object) {
            if (validation.path("routeProof").isObject()) {
                object.set("routeProof", bindRouteProof(validation.path("routeProof"), id, revision,
                        input.path("plan").path("inputSnapshot")));
            }
            // 가상 계획의 유효성과 실제 램프 물리 검증은 별도로 기록한다.
            boolean verified = "VERIFIED".equals(validation.path("physicalRampStatus").asString())
                    && validation.path("animationEligible").asBoolean(false);
            if (!verified) PlacementValidationPolicy.applyVirtualResult(object);
        }
        return transaction.execute(
                status -> {
                    requireSameInput(input, validationInput(actor, id, revision, approve));
                    boolean physicalRouteVerified = "VERIFIED".equals(
                                    validation.path("physicalRampStatus").asString())
                            && validation.path("animationEligible").asBoolean(false);
                    boolean virtualPlanValid = PlacementValidationPolicy.canApproveVirtualPlan(validation);
                    if (approve && (!validation.path("valid").asBoolean(false)
                            || (!physicalRouteVerified && !virtualPlanValid))) {
                        throw conflict("PLACEMENT_INVALID", "배치안 검증 실패 · "
                                + validation.path("reason").asString(
                                        physicalRouteVerified ? "검증 결과를 확인해 주세요."
                                                : "PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE"));
                    }
                    if (approve && !physicalRouteVerified) {
                        // 계획만 확정하며 실제 램프 개방은 별도 물리 검증을 요구한다.
                        LOGGER.warn("가상 경로 배치 계획 확정: planId={}, voyageStopId={}", id, plan(id).stop);
                    }
                    placementPlans.saveValidation(id, currentValidation);
                    if (!approve) return currentValidation;
                    placementPlans.supersedeApproved(plan(id).stop);
                    placementPlans.approve(id, actor);
                    return detail(id);
                });
    }

    // 현재 revision과 배치 대상 상태를 다시 확인하고 기존 선적 차량의 누락·좌표 변경이 없는 검증 입력을 만든다.
    private ObjectNode validationInput(long actor, long id, int revision, boolean approve) {
        return validationInput(actor, id, revision, approve, false);
    }

    // 램프 개방 시 승인된 계획도 최신 차량·갑판 입력으로 경로를 다시 검증한다.
    @Transactional
    public void verifyArrivalRampOpen(long actor, long stopId, boolean demo) {
        var stop = writable(scopeForUpdate(actor, stopId));
        var input = snapshot(stop);
        var visited = new java.util.ArrayList<Long>();
        for (var visit : input.path("route"))
            if (visit.path("stopOrder").asInt() < stop.order) visited.add(visit.path("id").asLong());
        var positions = placementPlans.approvedPositions(stop.voyage, visited);
        var checkedPlans = new HashSet<Long>();
        boolean found = false;
        for (var vehicle : input.path("fullManifest")) {
            if (!"LOADED".equals(vehicle.path("status").asString())
                    || vehicle.path("alightingStopOrder").asInt() != stop.order) continue;
            found = true;
            var position = positions.get(vehicle.path("id").asLong());
            // 하선 차량의 실측 선적 위치가 이전 승인 위치와 일치해야 한다.
            if (!matchesApprovedPosition(vehicle.path("actualPosition"), position))
                throw conflict("LOADED_POSITION_UNVERIFIED", "하선 차량의 실제 위치와 이전 승인 배치를 확인해 주세요.");
            var validation = placementPlans.findDetailRow(position.getPlacementPlanId()).path("validationResult");
            if (!validation.path("valid").asBoolean(false))
                throw conflict("RAMP_ROUTE_INVALID", "이전 승인 배치의 경로 검증 결과가 필요합니다.");
            boolean unloadProof = false;
            for (var event : validation.path("routeProof").path("events")) {
                if (event.path("stopId").asLong(-1) == stopId
                        && event.path("reservationVehicleId").asLong(-1) == vehicle.path("id").asLong()
                        && "UNLOAD".equals(event.path("action").asString())
                        && event.path("verified").asBoolean(false)) unloadProof = true;
            }
            if (!unloadProof) throw conflict("RAMP_ROUTE_INVALID", "현재 기항지의 하선 경로 검증이 필요합니다.");
            // 현재 차량의 하선 이벤트만 등록 램프 형상과 대조한다.
            var arrival = (ObjectNode) validation.deepCopy();
            var proof = (ObjectNode) arrival.path("routeProof");
            var originalEvents = proof.path("events");
            var events = proof.putArray("events");
            for (var event : originalEvents) {
                if (event.path("stopId").asLong(-1) == stopId
                        && event.path("reservationVehicleId").asLong(-1) == vehicle.path("id").asLong()
                        && "UNLOAD".equals(event.path("action").asString())) events.add(event.deepCopy());
            }
            String failure = demo ? RampGeometryValidation.demoFailure(input, arrival)
                    : RampGeometryValidation.failure(input, arrival);
            if (failure != null) throw conflict(failure, "현재 기항지 하선 경로와 등록 램프를 확인해 주세요.");

        }
        if (!found) throw conflict("NO_READY_VEHICLES", "이 기항지에서 하선할 선적 차량이 없습니다.");
        if (!demo) {
            String rampFailure = RampGeometryValidation.openFailure(input);
            if (rampFailure != null) throw conflict(rampFailure, RampGeometryValidation.geometryHelp(input));
        }
    }

    @Transactional
    public void verifyForRampOpen(long actor, long id, int revision, boolean demo) {
        var input = validationInput(actor, id, revision, false, true);
        boolean manual = false;
        for (var row : input.path("plan").path("placements"))
            manual |= row.path("isManuallyModified").asBoolean(false);
        var result = engine.request(manual ? "validate-manual" : "validate", input);
        if (!PlacementValidationPolicy.canApproveVirtualPlan(result)) {
            throw conflict("RAMP_ROUTE_INVALID", "램프 개방 경로 검증 실패 · "
                    + result.path("reason").asString("검증된 경로가 없습니다."));
        }
        // 시연에서도 가능한 제원 검사를 수행하고 가정 치수는 물리 검증 완료로 저장하지 않는다.
        String rampFailure = demo ? RampGeometryValidation.demoFailure(input, result)
                : RampGeometryValidation.failure(input, result);
        if (rampFailure != null) throw conflict(rampFailure, RampGeometryValidation.geometryHelp(input));
        if (!demo) {
        // The engine's saved virtual gate can differ from the registered ramp.
        // Replan transit only, in event order, against the same registered geometry.
        var rampPaths = RampOpeningPathValidation.validate(input, result);
        if (rampPaths.failure() != null)
            throw conflict(rampPaths.failure(), "차량 " + rampPaths.vehicleId() + " · 등록 램프 이동 경로를 확인해 주세요.");
        }
        requireSameInput(input, validationInput(actor, id, revision, false, true));
    }

    private ObjectNode validationInput(long actor, long id, int revision, boolean approve, boolean approvedCheck) {
        var stop = writable(scopeForUpdate(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, revision);
        if (approvedCheck) {
            if (!"APPROVED".equals(current.status) || current.mode == Mode.VIRTUAL)
                throw conflict("PLACEMENT_NOT_APPROVED", "승인된 운영 배치안이 필요합니다.");
        } else {
            requireDraft(current);
        }
        if (approve && current.mode == Mode.VIRTUAL) {
            throw conflict("VIRTUAL_PLACEMENT", "가상 배치안은 승인할 수 없습니다.");
        }
        if (placementPlans.hasMissingLoadedVehicles(id, stop.voyage, stop.order)) {
            throw conflict(
                    "LOADED_POSITION_CHANGED",
                    "Retain all vehicles that remain on board at their recorded positions.");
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

    // 실제 배치에는 계속 선적되는 차량과 현재 기항지의 접수·계근 완료 차량을 사용합니다.
    private ObjectNode recommendationInput(Stop stop, Mode mode) {
        return recommendationInput(stop, mode, true);
    }

    // 실제 운영 배치는 체크인·계근 차량이 없으면 빈 초안을 만들지 않는다.
    private void requireReadyVehicles(JsonNode input, Mode mode) {
        if (mode != Mode.VIRTUAL && input.path("vehicles").isEmpty()) {
            throw emptyPlacement(input, null);
        }
    }

    // 해당 기항지의 예약·체크인·계근 수와 저장된 좌표 수를 오류 응답과 로그에 남긴다.
    private AdminRequestException emptyPlacement(JsonNode input, Long planId) {
        int order = input.path("currentStopOrder").asInt();
        int reserved = 0;
        int checkedIn = 0;
        int weighed = 0;
        int loaded = 0;
        for (var vehicle : input.path("fullManifest")) {
            if ("LOADED".equals(vehicle.path("status").asString())) loaded++;
            if (vehicle.path("boardingStopOrder").asInt() != order) continue;
            if ("RESERVED".equals(vehicle.path("status").asString())) reserved++;
            if ("CHECKED_IN".equals(vehicle.path("status").asString())) {
                checkedIn++;
                if (vehicle.path("actualWeightKg").isNumber()
                        && vehicle.path("actualWeightKg").asDouble() > 0
                        && !"TEMP_EXIT".equals(vehicle.path("yardState").asString())) weighed++;
            }
        }
        var context = new java.util.LinkedHashMap<String, Object>();
        context.put("voyageId", input.path("voyageId").asLong());
        context.put("stopId", input.path("voyageStopId").asLong());
        if (planId != null) context.put("planId", planId);
        context.put("reservedCount", reserved);
        context.put("checkedInCount", checkedIn);
        context.put("weighedCount", weighed);
        context.put("loadedCount", loaded);
        context.put("placementCount", input.path("plan").path("placements").size());
        LOGGER.warn("배치 준비 차량 또는 좌표 없음: {}", context);
        String detail = planId == null
                ? "체크인과 계근을 완료한 차량이 없어 운영 배치를 생성할 수 없습니다."
                : "차량 좌표가 없는 배치안은 검증하거나 확정할 수 없습니다. 체크인과 계근을 확인한 후 배치를 다시 생성해 주세요.";
        return new AdminRequestException(HttpStatus.CONFLICT, "NO_READY_VEHICLES",
                detail, context);
    }
    private ObjectNode recommendationInput(Stop stop, Mode mode, boolean lockLayout) {
        if (lockLayout) inputs.lockLayout(stop.vessel);
        // 재배치는 저장 유형을 유지하고 엔진에는 실제 배치 계약으로 전달한다.
        var snapshot = snapshot(stop).put("executionMode", mode == Mode.REARRANGEMENT ? Mode.FINAL.name() : mode.name());
        if (mode == Mode.VIRTUAL) return snapshot;
        var eligible = json.createArrayNode();
        for (var vehicle : snapshot.path("vehicles")) {
            boolean staysOnBoard = "LOADED".equals(vehicle.path("status").asString());
            boolean checkedInHere = vehicle.path("boardingStopOrder").asInt() == stop.order
                    && vehicle.path("alightingStopOrder").asInt() > stop.order
                    && "CHECKED_IN".equals(vehicle.path("status").asString())
                    && !"TEMP_EXIT".equals(vehicle.path("yardState").asString());
            if (checkedInHere && (!vehicle.path("actualWeightKg").isNumber()
                    || vehicle.path("actualWeightKg").asDouble() <= 0)) {
                throw conflict("MEASUREMENT_REQUIRED", "계근값이 없어 배치를 생성할 수 없습니다. 차량: "
                        + vehicle.path("plateNumber").asString("") + " (ID " + vehicle.path("id").asLong() + ")");
            }
            boolean readyAtThisStop =
                    vehicle.path("boardingStopOrder").asInt() == stop.order
                            && "CHECKED_IN".equals(vehicle.path("status").asString())
                            && vehicle.path("actualWeightKg").isNumber()
                            && !"TEMP_EXIT".equals(vehicle.path("yardState").asString());
            if (staysOnBoard || (vehicle.path("alightingStopOrder").asInt() > stop.order && readyAtThisStop)) {
                eligible.add(vehicle);
            }
        }
        snapshot.set("vehicles", eligible);
        var stops = new java.util.ArrayList<Long>();
        for (var visit : snapshot.path("route"))
            if (visit.path("stopOrder").asInt() <= stop.order) stops.add(visit.path("id").asLong());
        var positions = placementPlans.approvedPositions(stop.voyage, stops);
        var retained = snapshot.putObject("retainedPositions");
        for (var vehicle : eligible) {
            if (!"LOADED".equals(vehicle.path("status").asString())) continue;
            long id = vehicle.path("id").asLong();
            var p = positions.get(id);
            var actual = vehicle.path("actualPosition");
            if (p == null || actual.path("deckId").asLong(-1) != p.getVesselDeckId()
                    || !actual.path("xMm").isNumber() || !actual.path("yMm").isNumber()
                    || actual.path("xMm").decimalValue().compareTo(p.getXMm()) != 0
                    || actual.path("yMm").decimalValue().compareTo(p.getYMm()) != 0
                    || actual.path("rotationDeg").asInt(-1) != p.getRotationDeg())
                throw conflict("LOADED_POSITION_UNVERIFIED", "승인 계획과 실제 선적 좌표가 일치하지 않습니다. 차량 ID: " + id);
            retained.putObject(Long.toString(id)).put("deckId", p.getVesselDeckId())
                    .put("xMm", p.getXMm()).put("yMm", p.getYMm())
                    .put("rotationDeg", p.getRotationDeg());
        }
        return snapshot;
    }

    private void requireSameInput(JsonNode expected, JsonNode current) {
        // JSONB를 다시 읽으면 정수 노드 타입이 달라질 수 있어 같은 JSON 형식으로 정규화한 뒤 입력을 비교한다.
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
                key.append(
                        key.isEmpty()
                                ? part
                                : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            result.set(key.toString(), field.getValue());
        }
        return result;
    }

    private static Stop writable(Stop stop) {
        if (!stop.writable) {
            throw conflict(
                    "PLACEMENT_STOP_CLOSED",
                    "Placement plans for a departed or closed stop cannot be changed.");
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
            throw conflict(
                    "PLACEMENT_NOT_DRAFT",
                    "Only draft plans can be changed, validated or reviewed.");
        }
    }

    private static AdminRequestException conflict(String code, String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND,
                "PLACEMENT_NOT_FOUND",
                "Assigned placement resource not found.");
    }
}

