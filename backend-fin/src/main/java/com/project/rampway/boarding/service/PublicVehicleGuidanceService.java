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

    public PublicVehicleGuidanceService(BoardingCallService calls, VoyageStopRepository stops,
            VehiclePlacementRepository placements) {
        this.calls = calls;
        this.stops = stops;
        this.placements = placements;
    }

    public record Boarding(String phase, String plateNumber, Integer loadingOrder, Instant calledAt,
                           String nextPlateNumber, Integer nextLoadingOrder) {}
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
