package com.project.rampway.boarding.service;

import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

// 전광판에는 현재 호출과 확정된 하선 계획의 최소 정보만 반환한다.
@Service
@Transactional(readOnly = true)
public class PublicVehicleGuidanceService {
    private final BoardingCallService calls;
    private final VoyageStopRepository stops;
    private final VehiclePlacementRepository placements;
    private final com.project.rampway.placement.repository.PlacementPlanRepository plans;

    public PublicVehicleGuidanceService(BoardingCallService calls, VoyageStopRepository stops,
            VehiclePlacementRepository placements,
            com.project.rampway.placement.repository.PlacementPlanRepository plans) {
        this.calls = calls;
        this.stops = stops;
        this.placements = placements;
        this.plans = plans;
    }

    public record Boarding(String phase, String plateNumber, Integer loadingOrder, Instant calledAt,
                           String nextPlateNumber, Integer nextLoadingOrder) {}
    public record BoardingNotice(Long stopId, String vesselName) {}

    public record PlacementNotice(Long planId, Long stopId, String vesselName, boolean departureWithinThirtyMinutes) {}
    public record OperationNotice(String key, Long stopId, String vesselName, String type, List<String> destinations) {}

    // 승인과 첫 기항지 운항 시작 시각을 기준으로 터미널 안내를 구성한다.
    public List<OperationNotice> operationNotices(long stop) {
        var target = stops.findById(stop).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var voyage = target.getVoyageIdReference();
        var vessel = voyage == null ? null : voyage.getVesselIdReference();
        if (vessel == null || vessel.getName() == null || !Boolean.TRUE.equals(target.getBoardingAllowed())
                || "CANCELLED".equals(voyage.getStatus()) || "COMPLETED".equals(voyage.getStatus())) return List.of();
        var now = Instant.now();
        var cutoff = now.minusSeconds(120);
        var notices = new java.util.ArrayList<OperationNotice>();
        plans.findByVoyageStopId(stop).stream()
                .filter(p -> "APPROVED".equals(p.getStatus())
                        && ("FINAL".equals(p.getExecutionMode()) || "REARRANGEMENT".equals(p.getExecutionMode()))
                        && p.getApprovedAt() != null && !p.getApprovedAt().isBefore(cutoff)
                        && !p.getApprovedAt().isAfter(now))
                .max(Comparator.comparing(com.project.rampway.placement.entity.PlacementPlan::getApprovedAt))
                .ifPresent(p -> notices.add(new OperationNotice("APPROVED:" + p.getId(), stop, vessel.getName(), "APPROVED", List.of())));
        var started = target.getActualArrivalAt();
        if (target.getStopOrder() == 1 && started != null && !started.isBefore(cutoff) && !started.isAfter(now)
                && target.getActualDepartureAt() == null) {
            notices.add(new OperationNotice("START:" + stop, stop, vessel.getName(), "START", List.of()));
        }
        var changed = target.getUpdatedAt();
        if ("OPEN".equals(target.getRampState()) && target.getActualDepartureAt() == null
                && changed != null && !changed.isBefore(cutoff) && !changed.isAfter(now)) {
            var destinations = stops.findByVoyageIdOrderByStopOrderAsc(voyage.getId()).stream()
                    .filter(s -> s.getStopOrder() > target.getStopOrder() && Boolean.TRUE.equals(s.getAlightingAllowed()))
                    .map(s -> s.getPortIdReference())
                    .filter(java.util.Objects::nonNull).map(p -> p.getName()).distinct().toList();
            notices.add(new OperationNotice("RAMP_OPEN:" + stop + ":" + changed, stop, vessel.getName(), "RAMP_OPEN", destinations));
        }
        return notices;
    }

    // 최근 운영 배치 생성만 방송 대상으로 반환해 오래된 배치의 재방송을 줄인다.
    public PlacementNotice placementNotice(long stop) {
        var target = stops.findById(stop).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var voyage = target.getVoyageIdReference();
        var now = Instant.now();
        var departure = target.getScheduledDepartureAt();
        if (!Boolean.TRUE.equals(target.getBoardingAllowed()) || voyage == null
                || target.getActualDepartureAt() != null || departure == null || !now.isBefore(departure)
                || departure == null
                || "CANCELLED".equals(voyage.getStatus()) || "COMPLETED".equals(voyage.getStatus())) return null;
        var vessel = voyage.getVesselIdReference();
        if (vessel == null || vessel.getName() == null) return null;
        return plans.findByVoyageStopId(stop).stream()
                .filter(p -> ("FINAL".equals(p.getExecutionMode()) || "REARRANGEMENT".equals(p.getExecutionMode()))
                        && ("DRAFT".equals(p.getStatus()) || "APPROVED".equals(p.getStatus()))
                        && p.getCreatedAt() != null && !p.getCreatedAt().isBefore(now.minusSeconds(120))
                        && !p.getCreatedAt().isAfter(now))
                .max(Comparator.comparing(com.project.rampway.placement.entity.PlacementPlan::getCreatedAt)
                        .thenComparing(com.project.rampway.placement.entity.PlacementPlan::getId))
                .map(p -> new PlacementNotice(p.getId(), stop, vessel.getName(),
                        !departure.isBefore(p.getCreatedAt()) && !departure.isAfter(p.getCreatedAt().plusSeconds(1800))))
                .orElse(null);
    }

    // 생성된 실제 배치안과 해당 기항지의 예정 출항 시각을 기준으로 안내한다.
    public BoardingNotice boardingNotice(long stop) {
        var target = stops.findById(stop).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var voyage = target.getVoyageIdReference();
        var departure = target.getScheduledDepartureAt();
        var now = Instant.now();
        if (!Boolean.TRUE.equals(target.getBoardingAllowed()) || departure == null
                || now.isBefore(departure.minusSeconds(1800)) || !now.isBefore(departure)
                || target.getActualDepartureAt() != null || voyage == null
                || "CANCELLED".equals(voyage.getStatus()) || "COMPLETED".equals(voyage.getStatus())) return null;
        boolean exists = plans.findByVoyageStopId(stop).stream().anyMatch(p ->
                ("FINAL".equals(p.getExecutionMode()) || "REARRANGEMENT".equals(p.getExecutionMode()))
                && ("DRAFT".equals(p.getStatus()) || "APPROVED".equals(p.getStatus())));
        var vessel = voyage.getVesselIdReference();
        return exists && vessel != null && vessel.getName() != null
                ? new BoardingNotice(stop, vessel.getName()) : null;
    }

    public record Alighting(String plateNumber, Integer unloadingOrder) {}

    public Boarding boarding(long stop) {
        var current = calls.currentForGuidance(stop).current();
        var next = calls.nextForGuidance(stop, current);
        return current == null ? new Boarding("NOT_CURRENTLY_CALLED", null, null, null, null, null)
                : new Boarding(current.phase().name(), current.plateNumber(),
                        current.loadingOrder(), current.calledAt(),
                        next == null ? null : next.plateNumber(), next == null ? null : next.loadingOrder());
    }

    public List<Alighting> alighting(long stop) {
        var target = stops.findById(stop).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var latest = new HashMap<Long, com.project.rampway.placement.entity.VehiclePlacement>();
        for (var p : placements.findByVoyageId(target.getVoyageId())) {
            var plan = p.getPlacementPlanIdReference();
            var vehicle = p.getReservationVehicleIdReference();
            if (plan == null || vehicle == null || !"APPROVED".equals(plan.getStatus())
                    || !("FINAL".equals(plan.getExecutionMode()) || "REARRANGEMENT".equals(plan.getExecutionMode()))) continue;
            var planStop = stops.findById(plan.getVoyageStopId()).orElse(null);
            if (planStop == null || planStop.getStopOrder() > target.getStopOrder()) continue;
            latest.merge(p.getReservationVehicleId(), p, (a, b) -> {
                var ap = a.getPlacementPlanIdReference();
                var bp = b.getPlacementPlanIdReference();
                var as = stops.findById(ap.getVoyageStopId()).orElseThrow();
                var bs = stops.findById(bp.getVoyageStopId()).orElseThrow();
                int order = Integer.compare(as.getStopOrder(), bs.getStopOrder());
                return order > 0 || (order == 0 && ap.getVersion() >= bp.getVersion()) ? a : b;
            });
        }
        return latest.values().stream().filter(p -> {
            var vehicle = p.getReservationVehicleIdReference();
            var booking = vehicle.getReservationIdReference();
            return "LOADED".equals(vehicle.getStatus()) && booking != null
                    && Long.valueOf(stop).equals(booking.getAlightingStopId()) && p.getUnloadingOrder() != null;
        }).sorted(Comparator.comparing(com.project.rampway.placement.entity.VehiclePlacement::getUnloadingOrder))
                .map(p -> new Alighting(p.getReservationVehicleIdReference().getPlateNumber(), p.getUnloadingOrder()))
                .toList();
    }
}
