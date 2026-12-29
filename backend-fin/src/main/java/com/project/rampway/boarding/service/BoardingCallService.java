package com.project.rampway.boarding.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.boarding.dto.BoardingCallDto.*;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.plates.repository.PlateLogRepository;
import org.springframework.data.domain.PageRequest;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class BoardingCallService {
    private static final Duration EXPIRATION = Duration.ofHours(2);
    private final Map<Long, Queue> queues = new ConcurrentHashMap<>();
    private final Map<Long, Long> operators = new ConcurrentHashMap<>();
    private final Map<Long, Long> pendingApproval = new ConcurrentHashMap<>();
    private final Set<Long> decisions = ConcurrentHashMap.newKeySet();
    private final Map<Long, List<Update>> updates = new ConcurrentHashMap<>();
    private final AdminScopeService scope;
    private final VoyageStopRepository stops;
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final StopAssignmentRepository assignments;
    private final PlateLogRepository plates;
    private final com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard;

    public BoardingCallService(AdminScopeService scope, VoyageStopRepository stops,
            PlacementPlanRepository plans, VehiclePlacementRepository placements, StopAssignmentRepository assignments,
            PlateLogRepository plates, com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard) {
        this.scope = scope;
        this.stops = stops;
        this.plans = plans;
        this.placements = placements;
        this.assignments = assignments;
        this.plates = plates;
        this.modeGuard = modeGuard;
    }

    private record Queue(long planId, Call current, Set<Long> skipped, Instant updatedAt) {}
    private record Candidate(Call call, boolean ready) {}

    public State current(long actor, long stop) {
        authorize(actor, stop);
        return currentForGuidance(stop);
    }

    // 조회 전용 안내에서 현재 호출을 확인한다. 호출 상태를 변경하지 않는다.
    public State currentForGuidance(long stop) {
        var target = stops.findById(stop).orElseThrow(AdminScopeService::forbidden);
        if (!isOpen(target)) return new State(null);
        Queue queue = queues.get(stop);
        if (expired(queue, Instant.now()) || queue.current() == null) return new State(null);
        var plan = approvedPlan(stop);
        if (plan == null || !plan.getId().equals(queue.planId())) return new State(null);
        return new State(eligibleVehicles(plan.getId(), stop).stream()
                .anyMatch(row -> row.ready() && row.call().vehicleId() == queue.current().vehicleId())
                ? queue.current() : null);
    }

    // 호출 순서를 조회만 한다. 실제 호출 큐를 진행하거나 미준비 차량을 호출하지 않는다.
    public Call nextForGuidance(long stop, Call current) {
        if (current == null) return null;
        Queue queue = queues.get(stop);
        if (expired(queue, Instant.now()) || queue.current() == null
                || queue.current().vehicleId() != current.vehicleId()) return null;
        var plan = approvedPlan(stop);
        if (plan == null || !plan.getId().equals(queue.planId())) return null;
        return eligibleVehicles(plan.getId(), stop).stream()
                .filter(row -> row.call().vehicleId() != current.vehicleId()
                        && !queue.skipped().contains(row.call().vehicleId()))
                .findFirst().filter(Candidate::ready).map(Candidate::call).orElse(null);
    }

    public State call(long actor, long stop, String action, Long expectedVehicle) {
        authorize(actor, stop);
        modeGuard.requireOperationalStop(actor, stop);
        if (decisions.contains(stop)) throw conflict("BOARDING_DECISION_BUSY", "현장 확인을 처리하고 있습니다.");
        if (!Set.of("next", "recall", "skip").contains(action)) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CALL_ACTION", "호출 동작을 확인해 주세요.");
        }
        var target = stops.findById(stop).orElseThrow(AdminScopeService::forbidden);
        if (!isOpen(target)) throw conflict("RAMP_CLOSED", "승선 중인 기항지의 램프를 먼저 열어 주세요.");
        var plan = approvedPlan(stop);
        if (plan == null) throw conflict("APPROVED_PLACEMENT_REQUIRED", "승인된 실제 배치안이 필요합니다.");
        var waiting = pendingApproval.get(stop);
        if (waiting != null && waiting.equals(plan.getId())) {
            throw conflict("REPLAN_APPROVAL_REQUIRED", "재배치안을 확정한 후 다음 차량을 호출해 주세요.");
        }
        if (waiting != null) pendingApproval.remove(stop, waiting);
        operators.putIfAbsent(stop, actor);
        var candidates = eligibleVehicles(plan.getId(), stop);
        var now = Instant.now();
        queues.entrySet().removeIf(entry -> expired(entry.getValue(), now));
        var queue = queues.compute(stop, (id, before) ->
                advance(before, plan.getId(), candidates, action, expectedVehicle, now));
        return new State(queue.current());
    }

    private static Queue advance(Queue before, long plan, List<Candidate> candidates,
            String action, Long expected, Instant now) {
        boolean samePlan = before != null && before.planId() == plan;
        Call current = samePlan ? before.current() : null;
        Set<Long> skipped = samePlan ? new HashSet<>(before.skipped()) : new HashSet<>();
        boolean eligible = current != null && candidates.stream()
                .anyMatch(row -> row.ready() && row.call().vehicleId() == current.vehicleId());
        if (!"next".equals(action)) {
            if (!eligible || expected == null || current.vehicleId() != expected) {
                throw conflict("BOARDING_CALL_CHANGED", "현재 호출이 바뀌었습니다. 새로고침 후 다시 시도해 주세요.");
            }
            if (current.phase() == BoardingCallPhase.NO_SHOW_ALERTED) {
                throw conflict("FIELD_CONFIRMATION_REQUIRED", "현장 관리자가 탑승 또는 미탑승을 확인해 주세요.");
            }
            if (current.phase() == BoardingCallPhase.ENTERED) {
                throw conflict("FIELD_CONFIRMATION_REQUIRED", "진입한 차량의 선적 완료 여부를 확인해 주세요.");
            }
            if ("recall".equals(action)) {
                return new Queue(plan, remind(current, now), Set.copyOf(skipped), now);
            }
            skipped.add(current.vehicleId());
        } else if (eligible) {
            return before;
        }
        Call next = candidates.stream().filter(row -> !skipped.contains(row.call().vehicleId())).findFirst()
                .filter(Candidate::ready).map(Candidate::call).orElse(null);
        return new Queue(plan, next == null ? null : stamp(next, now), Set.copyOf(skipped), now);
    }

    private PlacementPlan approvedPlan(long stop) {
        return plans.findByVoyageStopIdOrderByVersionDesc(stop).stream()
                .filter(p -> "APPROVED".equals(p.getStatus())
                        && Set.of("FINAL", "REARRANGEMENT").contains(p.getExecutionMode()))
                .findFirst().orElse(null);
    }

    private List<Candidate> eligibleVehicles(long plan, long stop) {
        return placements.findByPlacementPlanId(plan).stream()
                .filter(p -> p.getLoadingOrder() != null && p.getLoadingOrder() > 0)
                .sorted(Comparator.comparing(VehiclePlacement::getLoadingOrder)
                        .thenComparing(VehiclePlacement::getReservationVehicleId))
                .map(p -> {
                    var vehicle = p.getReservationVehicleIdReference();
                    var reservation = vehicle == null ? null : vehicle.getReservationIdReference();
                    if (reservation == null || !Long.valueOf(stop).equals(reservation.getBoardingStopId())
                            || !Set.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(reservation.getStatus())
                            || !Set.of("RESERVED", "CHECKED_IN").contains(vehicle.getStatus())) return null;
                    boolean ready = "CHECKED_IN".equals(vehicle.getStatus()) && vehicle.getActualWeightKg() != null
                            && !"TEMP_EXIT".equals(vehicle.getYardState());
                    return new Candidate(new Call(vehicle.getId(), p.getLoadingOrder(), vehicle.getPlateNumber(),
                            null, null, null), ready);
                })
                .filter(java.util.Objects::nonNull)
                .toList();
    }

    private void authorize(long actor, long stop) {
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, false);
    }

    private static boolean isOpen(com.project.rampway.voyages.entity.VoyageStop stop) {
        return "BOARDING".equals(stop.getStatus()) && Boolean.TRUE.equals(stop.getBoardingAllowed())
                && stop.getActualArrivalAt() != null && stop.getActualDepartureAt() == null
                && "OPEN".equals(stop.getRampState()) && stop.getRampClosedAt() == null;
    }

    private static boolean expired(Queue queue, Instant now) {
        return queue == null || !queue.updatedAt().plus(EXPIRATION).isAfter(now);
    }

    private static Call stamp(Call call, Instant now) {
        return new Call(call.vehicleId(), call.loadingOrder(), call.plateNumber(), now,
                BoardingCallPhase.CALLED, now.plusSeconds(60));
    }

    private static Call remind(Call call, Instant now) {
        var phase = call.phase().onTimeout();
        return new Call(call.vehicleId(), call.loadingOrder(), call.plateNumber(), call.calledAt(), phase,
                phase == BoardingCallPhase.NO_SHOW_ALERTED ? null : now.plusSeconds(60));
    }

    void rampChanged(RampChanged event) {
        if (event.open()) {
            operators.putIfAbsent(event.stop(), event.actor());
        } else {
            operators.remove(event.stop());
            queues.remove(event.stop());
            pendingApproval.remove(event.stop());
        }
    }

    public void tick() {
        tick(Instant.now());
    }

    void tick(Instant now) {
        for (var entry : operators.entrySet()) {
            long stop = entry.getKey();
            if (decisions.contains(stop)) continue;
            try {
                var state = call(entry.getValue(), stop, "next", null);
                if (state.current() == null) continue;
                queues.computeIfPresent(stop, (id, queue) -> {
                    var current = queue.current();
                    if (current != null && current.phase() != BoardingCallPhase.ENTERED && recognized(stop, current)) {
                        var entered = new Call(current.vehicleId(), current.loadingOrder(), current.plateNumber(),
                                current.calledAt(), BoardingCallPhase.ENTERED, null);
                        return new Queue(queue.planId(), entered, queue.skipped(), now);
                    }
                    return current != null && current.nextAt() != null && !current.nextAt().isAfter(now)
                            ? new Queue(queue.planId(), remind(current, now), queue.skipped(), now) : queue;
                });
            } catch (AdminRequestException expected) {
                // An open ramp during arrival or a draft awaiting approval is not a call-ready stop.
            }
        }
    }

    private boolean recognized(long stop, Call call) {
        if (call.calledAt() == null || call.plateNumber() == null) return false;
        String plate = call.plateNumber().replaceAll("[\\s\\p{Z}-]", "").toUpperCase(java.util.Locale.ROOT);
        if (plate.isBlank()) return false;
        return plates.findBoardingRecognitions(stop, call.vehicleId(), call.calledAt(), plate, PageRequest.of(0, 20))
                .stream().anyMatch(log -> Long.valueOf(call.vehicleId()).equals(log.getReservationVehicleId()));
    }

    public List<Alert> alerts(long actor) { return alerts(actor, false); }

    public List<Alert> alerts(long actor, boolean includeActive) {
        if (scope.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        return assignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                .map(a -> a.getVoyageStopId()).distinct()
                .filter(operators::containsKey)
                .map(stop -> {
                    Queue queue = queues.get(stop);
                    var target = stops.findById(stop).filter(BoardingCallService::isOpen).orElse(null);
                    var date = target == null || target.getScheduledDepartureAt() == null ? null
                            : target.getScheduledDepartureAt().atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate();
                    return new Alert(stop, target == null || queue == null ? null : queue.current(), date);
                })
                .filter(alert -> alert.current() != null && (includeActive || alert.current().phase() == BoardingCallPhase.REMINDER_2
                        || alert.current().phase() == BoardingCallPhase.NO_SHOW_ALERTED
                        || alert.current().phase() == BoardingCallPhase.ENTERED))
                .toList();
    }

    public Decision claimDecision(long actor, long stop, long vehicle) {
        if (scope.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, true);
        if (!decisions.add(stop)) throw conflict("BOARDING_DECISION_BUSY", "승선 확인을 처리하고 있습니다.");
        try {
            var active = queues.get(stop);
            var operator = operators.get(stop);
            var target = stops.findById(stop).orElseThrow(AdminScopeService::forbidden);
            var plan = approvedPlan(stop);
            if (operator == null || active == null || active.current() == null
                    || active.current().vehicleId() != vehicle || (active.current().phase() != BoardingCallPhase.REMINDER_2
                        && active.current().phase() != BoardingCallPhase.NO_SHOW_ALERTED
                        && active.current().phase() != BoardingCallPhase.ENTERED)
                    || !isOpen(target) || plan == null || !plan.getId().equals(active.planId())) {
                throw conflict("BOARDING_CALL_CHANGED", "현장 확인을 기다리는 현재 차량을 다시 확인해 주세요.");
            }
            return new Decision(active.current(), active.planId(), operator);
        } catch (RuntimeException failure) {
            decisions.remove(stop);
            throw failure;
        }
    }

    public void finishDecision(long stop, Long replanFrom) {
        if (replanFrom != null) {
            pendingApproval.put(stop, replanFrom);
            queues.remove(stop);
        }
        decisions.remove(stop);
    }

    public void recordUpdate(long stop, Call call, String status, Long job, Long plan) {
        var update = new Update(stop, call.vehicleId(), call.plateNumber(), status, job, plan, Instant.now());
        updates.compute(stop, (id, old) -> {
            var rows = new java.util.ArrayList<Update>();
            rows.add(update);
            if (old != null) rows.addAll(old.stream().limit(49).toList());
            return List.copyOf(rows);
        });
    }

    public List<Update> vesselUpdates(long actor, long stop) {
        authorize(actor, stop);
        return updates.getOrDefault(stop, List.of());
    }

    public List<Update> vesselUpdates(long actor) {
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        var result = new java.util.ArrayList<Update>();
        for (var stop : updates.keySet()) {
            try {
                authorize(actor, stop);
                result.addAll(updates.getOrDefault(stop, List.of()));
            } catch (AdminRequestException expected) {
                // 담당하지 않는 기항지는 제외한다.
            }
        }
        return result.stream().sorted(java.util.Comparator.comparing(Update::occurredAt).reversed())
                .limit(50).toList();
    }

    private static AdminRequestException conflict(String code, String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, message);
    }
}
