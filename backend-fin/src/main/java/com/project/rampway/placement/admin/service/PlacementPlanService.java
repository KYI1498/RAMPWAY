package com.project.rampway.placement.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.entity.*;
import com.project.rampway.placement.repository.*;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.vessels.repository.VesselDeckRepository;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

// 기항지별 배치 버전·차량 좌표·검증 결과·승인 상태와 미배치 사유를 저장한다.
@Service
public class PlacementPlanService {
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final UnplacedVehicleRepository unplaced;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final VesselDeckRepository decks;
    private final JpaJson json;

    public PlacementPlanService(
            PlacementPlanRepository plans,
            VehiclePlacementRepository placements,
            UnplacedVehicleRepository unplaced,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            VesselDeckRepository decks,
            JpaJson json) {
        this.plans = plans;
        this.placements = placements;
        this.unplaced = unplaced;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.decks = decks;
        this.json = json;
    }

    private PlacementPlan require(long id) {
        return plans.findById(id).orElseThrow();
    }

    // 기항지 배치안 수를 조회한다.
    public long countByStopId(long stop) {
        return plans.countByVoyageStopIdAndExecutionModeNot(stop, "VIRTUAL");
    }

    // 배치안을 버전 내림차순으로 조회하며 입력 스냅샷을 제외한다.
    public List<JsonNode> findPageByStopId(long stop, int page, int size) {
        return plans.findByVoyageStopIdAndExecutionModeNot(
                        stop, "VIRTUAL",
                        org.springframework.data.domain.PageRequest.of(
                                page,
                                size,
                                org.springframework.data.domain.Sort.by(
                                        org.springframework.data.domain.Sort.Direction.DESC,
                                        "version")))
                .map(
                        p -> {
                            var node = (tools.jackson.databind.node.ObjectNode) json.view(p);
                            node.remove("inputSnapshot");
                            return (JsonNode) node;
                        })
                .getContent();
    }

    // 초안 교체 전 기존 차량 좌표를 삭제·반영한다.
    public void deletePlacements(long id) {
        placements.deleteByPlacementPlanId(id);
        placements.flush();
    }

    // 초안 revision을 증가시키고 이전 검증 결과를 제거한다.
    public void advanceRevision(long id) {
        var plan = require(id);
        plan.setRevision(plan.getRevision() + 1);
        plan.setValidationResult(null);
        plans.save(plan);
    }

    // 새 계획 승인 전에 기존 승인 계획을 SUPERSEDED로 변경한다.
    public void supersedeApproved(long stop) {
        for (var plan : plans.findByVoyageStopId(stop)) {
            if ("APPROVED".equals(plan.getStatus())) {
                plan.setStatus("SUPERSEDED");
                plans.save(plan);
            }
        }
        plans.flush();
    }

    // 승인 관리자·시각과 APPROVED 상태를 저장한다.
    public void approve(long id, long actor) {
        var p = require(id);
        p.setStatus("APPROVED");
        p.setApprovedBy(actor);
        p.setApprovedAt(Instant.now().truncatedTo(MICROS));
        plans.save(p);
    }

    // 반려 관리자·시각·사유와 REJECTED 상태를 저장한다.
    public void reject(long id, long actor, String reason) {
        var p = require(id);
        p.setStatus("REJECTED");
        p.setRejectedBy(actor);
        p.setRejectedAt(Instant.now().truncatedTo(MICROS));
        p.setRejectionReason(reason);
        plans.save(p);
    }

    // AI 작업의 후보 ID를 우선순위 순으로 조회한다.
    public List<Long> findCandidateIds(long job) {
        return plans.findAll((r, q, cb) -> cb.equal(r.get("jobId"), job)).stream()
                .sorted(Comparator.comparing(PlacementPlan::getCandidateRank))
                .map(PlacementPlan::getId)
                .toList();
    }

    // 승인 이력이 있는 계획 중 현재 방문까지의 가장 최근 좌표를 차량별로 선택한다.
    public Map<Long, VehiclePlacement> approvedPositions(long voyage, List<Long> orderedStops) {
        var result = new HashMap<Long, VehiclePlacement>();
        var ordered = plans.findByVoyageId(voyage).stream()
                .filter(p -> p.getApprovedAt() != null
                        && Set.of("APPROVED", "SUPERSEDED").contains(p.getStatus())
                        && orderedStops.contains(p.getVoyageStopId()))
                .sorted(Comparator.comparingInt((PlacementPlan p) -> orderedStops.indexOf(p.getVoyageStopId()))
                        .thenComparing(PlacementPlan::getApprovedAt)
                        .thenComparingInt(PlacementPlan::getVersion).reversed()).toList();
        for (var plan : ordered)
            for (var position : placements.findByPlacementPlanId(plan.getId()))
                result.putIfAbsent(position.getReservationVehicleId(), position);
        return result;
    }

    public record UnloadSource(VehiclePlacement position, JsonNode validation, JsonNode event) {}

    public record UnloadOrder(long planId, int actionOrder, int eventSequence) {}

    // 실제 좌표와 일치하는 승인 위치에 연결된 하선 proof의 순서를 읽는다.
    public Map<Long, UnloadOrder> approvedUnloadOrders(long voyage, List<Long> visitedStops,
                                                       Map<Long, VehiclePlacement> positions, long stop) {
        var result = new HashMap<Long, UnloadOrder>();
        var ordered = plans.findByVoyageId(voyage).stream()
                .filter(p -> p.getApprovedAt() != null
                        && Set.of("APPROVED", "SUPERSEDED").contains(p.getStatus())
                        && visitedStops.contains(p.getVoyageStopId()))
                .sorted(Comparator.comparingInt((PlacementPlan p) -> visitedStops.indexOf(p.getVoyageStopId()))
                        .thenComparing(PlacementPlan::getApprovedAt).thenComparingInt(PlacementPlan::getVersion).reversed())
                .toList();
        for (var plan : ordered) {
            long planId = plan.getId();
            var matching = new HashMap<Long, VehiclePlacement>();
            for (var candidate : placements.findByPlacementPlanId(planId)) {
                var position = positions.get(candidate.getReservationVehicleId());
                if (position != null && position.getXMm() != null && position.getYMm() != null
                        && candidate.getXMm() != null && candidate.getYMm() != null
                        && Objects.equals(position.getVesselDeckId(), candidate.getVesselDeckId())
                        && position.getXMm().compareTo(candidate.getXMm()) == 0
                        && position.getYMm().compareTo(candidate.getYMm()) == 0)
                    matching.put(candidate.getReservationVehicleId(), candidate);
            }
            if (matching.isEmpty()) continue;
            var detail = findDetailRow(planId);
            var validation = detail.path("validationResult");
            var proof = validation.path("routeProof");
            if (!validation.path("valid").asBoolean(false) || proof.path("planId").asLong(-1) != planId
                    || proof.path("planRevision").asInt(-1) != detail.path("revision").asInt(-2)) continue;
            for (var event : proof.path("events")) {
                long vehicle = event.path("reservationVehicleId").asLong(-1);
                var position = matching.get(vehicle);
                if (position == null || result.containsKey(vehicle)) continue;
                if (event.path("stopId").asLong(-1) == stop
                        && "UNLOAD".equals(event.path("action").asString())
                        && event.path("verified").asBoolean(false)
                        && event.path("rotationDeg").asInt(-1) == 0
                        && event.path("xMm").isNumber() && event.path("yMm").isNumber()
                        && event.path("xMm").decimalValue().compareTo(position.getXMm()) == 0
                        && event.path("yMm").decimalValue().compareTo(position.getYMm()) == 0
                        && event.path("actionOrder").asInt(-1) > 0) {
                    result.put(vehicle, new UnloadOrder(planId, event.path("actionOrder").asInt(),
                            event.path("eventSequence").asInt()));
                }
            }
        }
        return result;
    }

    public Optional<UnloadSource> approvedUnloadSource(long voyage, List<Long> visitedStops,
            long stop, long vehicle, com.fasterxml.jackson.databind.JsonNode actual) {
        return approvedUnloadSource(voyage, visitedStops, stop, vehicle, actual == null ? null : json.view(actual));
    }

    // 하선 proof는 선택된 새 배치안이 아니라 실제 좌표를 승인한 계획에 연결한다.
    public Optional<UnloadSource> approvedUnloadSource(long voyage, List<Long> visitedStops,
            long stop, long vehicle, JsonNode actual) {
        if (actual == null || !actual.path("deckId").isIntegralNumber()
                || !actual.path("xMm").isNumber() || !actual.path("yMm").isNumber()
                || !actual.path("rotationDeg").isIntegralNumber() || actual.path("rotationDeg").asInt() != 0)
            return Optional.empty();
        var ordered = plans.findByVoyageId(voyage).stream()
                .filter(p -> p.getApprovedAt() != null && Set.of("APPROVED", "SUPERSEDED").contains(p.getStatus())
                        && visitedStops.contains(p.getVoyageStopId()))
                .sorted(Comparator.comparingInt((PlacementPlan p) -> visitedStops.indexOf(p.getVoyageStopId()))
                        .thenComparing(PlacementPlan::getApprovedAt).thenComparingInt(PlacementPlan::getVersion).reversed())
                .toList();
        for (var plan : ordered) {
            var position = placements.findByPlacementPlanId(plan.getId()).stream()
                    .filter(p -> p.getReservationVehicleId().equals(vehicle)
                            && p.getVesselDeckId().equals(actual.path("deckId").asLong())
                            && p.getXMm() != null && p.getYMm() != null
                            && p.getXMm().compareTo(actual.path("xMm").decimalValue()) == 0
                            && p.getYMm().compareTo(actual.path("yMm").decimalValue()) == 0)
                    .findFirst().orElse(null);
            if (position == null) continue;
            var validation = findDetailRow(plan.getId()).path("validationResult");
            var proof = validation.path("routeProof");
            if (!validation.path("valid").asBoolean(false) || proof.path("planId").asLong(-1) != plan.getId()
                    || proof.path("planRevision").asInt(-1) != plan.getRevision()) continue;
            for (var event : proof.path("events")) {
                if (event.path("stopId").asLong(-1) == stop
                        && event.path("reservationVehicleId").asLong(-1) == vehicle
                        && "UNLOAD".equals(event.path("action").asString())
                        && event.path("verified").asBoolean(false)
                        && event.path("xMm").isNumber() && event.path("yMm").isNumber()
                        && event.path("xMm").decimalValue().compareTo(position.getXMm()) == 0
                        && event.path("yMm").decimalValue().compareTo(position.getYMm()) == 0
                        && event.path("rotationDeg").asInt(-1) == 0)
                    return Optional.of(new UnloadSource(position, validation, event));
            }
        }
        return Optional.empty();
    }

    public void updateInputSnapshot(long id, JsonNode snapshot) {
        var plan = require(id);
        if (!"DRAFT".equals(plan.getStatus())) throw new IllegalStateException("Only draft snapshots may be updated.");
        plan.setInputSnapshot(json.persist(snapshot));
        plans.saveAndFlush(plan);
    }

    // 읽기 트랜잭션에서는 조회만 하고 변경 트랜잭션에서는 행을 잠가 상태·revision을 확인한다.
    public Optional<PlanRow> findPlan(long id) {
        var found =
                org.springframework.transaction.support.TransactionSynchronizationManager
                                .isCurrentTransactionReadOnly()
                        ? plans.findById(id)
                        : plans.findByIdForUpdate(id);
        return found.map(
                p ->
                        new PlanRow(
                                p.getId(),
                                p.getVoyageStopId(),
                                p.getRevision(),
                                p.getStatus(),
                                p.getExecutionMode()));
    }

    // 기항지별 다음 버전과 이전 계획·AI 작업·작성 관리자를 연결해 초안을 생성한다.
    public long insertPlan(
            long stop,
            long voyage,
            long vessel,
            Long parent,
            Long job,
            Integer rank,
            String mode,
            JsonNode input,
            Long actor) {
        var p = PlacementPlan.createForAdmin();
        p.setVoyageStopId(stop);
        p.setVoyageId(voyage);
        p.setVesselId(vessel);
        p.setVersion(
                plans.findByVoyageStopId(stop).stream()
                                .mapToInt(PlacementPlan::getVersion)
                                .max()
                                .orElse(0)
                        + 1);
        p.setPreviousPlanId(parent);
        p.setPlanType(job == null && !"VIRTUAL".equals(mode) ? "MANUAL" : "AUTO");
        p.setJobId(job);
        p.setCandidateRank(rank == null ? null : rank.shortValue());
        p.setExecutionMode(mode);
        p.setInputSnapshot(json.persist(input));
        p.setCreatedBy(actor);
        return plans.saveAndFlush(p).getId();
    }

    private boolean eligible(ReservationVehicle v, int order) {
        var r = reservations.findById(v.getReservationId()).orElseThrow();
        return r.getBoardingStopOrder() <= order
                && ("LOADED".equals(v.getStatus()) || r.getAlightingStopOrder() > order)
                && ("LOADED".equals(v.getStatus()) ||
                    List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(r.getStatus()))
                && List.of("RESERVED", "CHECKED_IN", "LOADED").contains(v.getStatus());
    }

    private boolean ready(ReservationVehicle v, int order) {
        var r = reservations.findById(v.getReservationId()).orElseThrow();
        return "LOADED".equals(v.getStatus())
                || (r.getBoardingStopOrder() == order
                        && "CHECKED_IN".equals(v.getStatus())
                        && v.getActualWeightKg() != null
                        && !"TEMP_EXIT".equals(v.getYardState()));
    }

    private boolean at(ReservationVehicle v, long deck, BigDecimal x, BigDecimal y) {
        var p = v.getActualPosition();
        return p != null
                && p.path("deckId").asLong() == deck
                && p.path("xMm").isNumber() && p.path("yMm").isNumber()
                && p.path("xMm").decimalValue().compareTo(x) == 0
                && p.path("yMm").decimalValue().compareTo(y) == 0;
    }

    // 예약 구간·차량·갑판·계근과 이미 선적한 차량의 고정 좌표를 검사하여 계획 좌표를 저장한다.
    public int insertPlacement(
            long id,
            long vessel,
            long voyage,
            int order,
            long vehicle,
            long deckId,
            BigDecimal x,
            BigDecimal y,
            Integer load,
            Integer unload,
            boolean fixed,
            boolean manual) {
        var v = vehicles.findByIdForUpdate(vehicle).orElseThrow();
        var d = decks.findById(deckId).orElseThrow();
        if (v.getVoyageId() != voyage
                || d.getVesselId() != vessel
                || !"ACTIVE".equals(d.getStatus())
                || !eligible(v, order)
                || (!"VIRTUAL".equals(require(id).getExecutionMode()) && !ready(v, order))
                || ("LOADED".equals(v.getStatus()) && (!fixed || !at(v, deckId, x, y))))
            return 0;
        var p = VehiclePlacement.createForAdmin();
        p.setPlacementPlanId(id);
        p.setReservationVehicleId(vehicle);
        p.setVesselDeckId(deckId);
        p.setXMm(x);
        p.setYMm(y);
        p.setLengthMm(v.getLengthMm());
        p.setWidthMm(v.getWidthMm());
        p.setHeightMm(v.getHeightMm());
        p.setWeightKg(v.getActualWeightKg() == null ? v.getWeightKg() : v.getActualWeightKg());
        p.setLoadingOrder(load);
        p.setUnloadingOrder(unload);
        p.setIsFixed(fixed);
        p.setIsManuallyModified(manual);
        p.setVoyageId(voyage);
        p.setVesselId(vessel);
        placements.saveAndFlush(p);
        return 1;
    }

    // 저장된 배치 차량 수와 중량 합계를 다시 계산한다.
    public void refreshTotals(long id) {
        var list = placements.findByPlacementPlanId(id);
        var p = require(id);
        p.setTotalVehicleCount(list.size());
        p.setTotalVehicleWeightKg(
                list.stream()
                        .map(VehiclePlacement::getWeightKg)
                        .reduce(BigDecimal.ZERO, BigDecimal::add));
        plans.save(p);
    }

    // 배치 변경 전 미배치 사유를 제거한다.
    public void deleteUnplaced(long id) {
        unplaced.deleteByPlacementPlanId(id);
        unplaced.flush();
    }

    // 계획에 없는 유효 예약 차량의 접수·복귀·계근 필요 사유를 저장한다.
    public void insertUnplaced(long id, long voyage, int order) {
        var assigned =
                placements.findByPlacementPlanId(id).stream()
                        .map(VehiclePlacement::getReservationVehicleId)
                        .collect(java.util.stream.Collectors.toSet());
        boolean virtual = "VIRTUAL".equals(require(id).getExecutionMode());
        for (var v : vehicles.findByVoyageId(voyage)) {
            if (!eligible(v, order) || assigned.contains(v.getId())) continue;
            var u = UnplacedVehicle.createForAdmin();
            u.setPlacementPlanId(id);
            u.setReservationVehicleId(v.getId());
            u.setVoyageId(voyage);
            u.setReasonCode(
                    !virtual && "RESERVED".equals(v.getStatus())
                            ? "CHECK_IN_REQUIRED"
                            : !virtual && "TEMP_EXIT".equals(v.getYardState())
                                    ? "VEHICLE_OFF_SITE"
                                    : !virtual && v.getActualWeightKg() == null
                                            ? "WEIGHT_REQUIRED"
                                            : "NOT_IN_PLAN");
            unplaced.save(u);
        }
    }

    // 기본 미배치 사유에 한해 AI의 상세 사유를 반영한다.
    public int recordEngineUnplacedReason(long id, long vehicle, String reason, JsonNode details) {
        var found = unplaced.findById(new UnplacedVehicle.Key(id, vehicle));
        if (found.isEmpty() || !"NOT_IN_PLAN".equals(found.get().getReasonCode())) return 0;
        var u = found.get();
        u.setReasonCode(reason);
        u.setDetails(json.persist(details));
        unplaced.save(u);
        return 1;
    }

    // 계획의 제원·중량·차량·갑판 상태를 현재 값과 대조하여 입력 변경을 판별한다.
    public boolean hasStalePlacements(long id, int order, boolean operational) {
        for (var p : placements.findByPlacementPlanId(id)) {
            var v = vehicles.findById(p.getReservationVehicleId()).orElseThrow();
            var d = decks.findById(p.getVesselDeckId()).orElseThrow();
            var weight = v.getActualWeightKg() == null ? v.getWeightKg() : v.getActualWeightKg();
            if (!"ACTIVE".equals(d.getStatus())
                    || !eligible(v, order)
                    || (operational && !ready(v, order))
                    || !Objects.equals(p.getLengthMm(), v.getLengthMm())
                    || !Objects.equals(p.getWidthMm(), v.getWidthMm())
                    || !Objects.equals(p.getHeightMm(), v.getHeightMm())
                    || p.getWeightKg().compareTo(weight) != 0) return true;
        }
        return false;
    }

    // 계속 선적되는 차량이 누락되거나 고정·실제 좌표가 변경되었는지 검사한다.
    public boolean hasMissingLoadedVehicles(long id, long voyage, int order) {
        var list = placements.findByPlacementPlanId(id);
        for (var v : vehicles.findByVoyageId(voyage)) {
            if (!"LOADED".equals(v.getStatus())) continue;
            if (list.stream()
                    .noneMatch(
                            p ->
                                    p.getReservationVehicleId().equals(v.getId())
                                            && Boolean.TRUE.equals(p.getIsFixed())
                                            && at(
                                                    v,
                                                    p.getVesselDeckId(),
                                                    p.getXMm(),
                                                    p.getYMm()))) return true;
        }
        return false;
    }

    // 해당 배치안의 AI 검증 결과를 저장한다.
    public void saveValidation(long id, JsonNode result) {
        var p = require(id);
        p.setValidationResult(json.persist(result));
        plans.save(p);
    }

    // 배치안 상세 정보를 조회한다.
    public JsonNode findDetailRow(long id) {
        return json.view(require(id));
    }

    // 기항지의 현재 승인 계획 ID를 조회한다.
    public Optional<Long> findApprovedId(long stop) {
        return plans.findByVoyageStopId(stop).stream()
                .filter(p -> "APPROVED".equals(p.getStatus()))
                .map(PlacementPlan::getId)
                .findFirst();
    }

    // 배치안의 차량 계획 좌표를 조회한다.
    public List<JsonNode> findPlacements(long id) {
        return placements.findByPlacementPlanId(id).stream().map(json::view).toList();
    }

    // 배치안의 미배치 차량 사유를 조회한다.
    public List<JsonNode> findUnplaced(long id) {
        return unplaced.findByPlacementPlanId(id).stream().map(json::view).toList();
    }

    public record PlanRow(long id, long stop, int revision, String status, String mode) {}
}
