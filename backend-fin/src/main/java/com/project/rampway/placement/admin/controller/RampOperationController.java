package com.project.rampway.placement.admin.controller;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.boarding.dto.BoardingCallDto.RampChanged;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import java.security.Principal;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/voyage-stops/{stop}/ramp")
public class RampOperationController {
    private final VoyageStopRepository stops;
    private final PlacementPlanRepository plans;
    private final AdminScopeService scope;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final ApplicationEventPublisher events;
    private final com.project.rampway.placement.admin.service.PlacementService placementService;
    private final com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard;
    private final boolean demoRampEnabled;

    public RampOperationController(VoyageStopRepository stops, PlacementPlanRepository plans,
                                   AdminScopeService scope, ReservationRepository reservations,
                                   ReservationVehicleRepository vehicles, ApplicationEventPublisher events,
                                   com.project.rampway.voyages.service.OperationalVoyageGuard modeGuard,
                                   com.project.rampway.placement.admin.service.PlacementService placementService,
                                   @org.springframework.beans.factory.annotation.Value("${rampway.placement.demo-ramp-enabled:false}") boolean demoRampEnabled) {
        this.stops = stops;
        this.plans = plans;
        this.scope = scope;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.events = events;
        this.modeGuard = modeGuard;
        this.placementService = placementService;
        this.demoRampEnabled = demoRampEnabled;
    }

    @PostMapping("/{action}")
    @Transactional
    public Map<String, Object> change(@PathVariable long stop, @PathVariable String action, Principal actor) {
        long member = Long.parseLong(actor.getName());
        if (scope.role(member) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(member, stop, false);
        modeGuard.requireOperationalStop(member, stop);
        if (!action.equals("open") && !action.equals("close"))
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_RAMP_ACTION", "램프 동작을 확인해 주세요.");
        var target = stops.findByIdForUpdate(stop).orElseThrow();
        // DB에 명시된 시연 항차만 가상 램프 진행을 허용한다.
        var voyage = target.getVoyageIdReference();
        boolean demo = demoRampEnabled || (voyage != null && isDemoVoyage(voyage.getStatusReason(), voyage.getVoyageNumber()));
        if (target.getRampClosedAt() != null) {
            if (action.equals("close")) return Map.of("rampState", "CLOSED", "rampFinalized", true);
            // 출항 전 실제 체류 중인 기항지만 폐쇄를 취소할 수 있다.
            if (target.getActualArrivalAt() == null || target.getActualDepartureAt() != null
                    || !java.util.Set.of("ARRIVED", "BOARDING").contains(target.getStatus()))
                throw conflict("출항하거나 종료된 기항지의 램프는 다시 열 수 없습니다.");
        }
        if (java.util.Set.of("DEPARTED", "COMPLETED", "CANCELLED").contains(target.getStatus()))
            throw conflict("종료된 기항지입니다.");
        if (action.equals("open")) {
            if (target.getActualArrivalAt() == null || target.getActualDepartureAt() != null
                    || !java.util.Set.of("ARRIVED", "BOARDING").contains(target.getStatus()))
                throw conflict("실제 입항한 기항지에서만 램프를 개방할 수 있습니다.");
            var approvedPlan = plans.findByVoyageStopId(stop).stream()
                    .filter(p -> p.getVoyageStopId().equals(stop)
                            && "APPROVED".equals(p.getStatus()) && !"VIRTUAL".equals(p.getExecutionMode()))
                    .max(java.util.Comparator.comparing(PlacementPlan -> PlacementPlan.getVersion(),
                            java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder())));
            boolean approved = approvedPlan.isPresent();
            // 입항 직후에는 기존 차량 하선을 위해 새 배치 승인 전에 램프를 연다.
            boolean unloadingArrival = "ARRIVED".equals(target.getStatus())
                    && Boolean.TRUE.equals(target.getAlightingAllowed());
            if (!approved && !unloadingArrival) throw conflict("승인된 실제 배치안이 필요합니다.");
            if (!approved && unloadingArrival) {
                // 하선은 현재 기항지의 새 배치안 대신 이전 기항지의 승인 배치와 실제 선적 좌표를 확인한다.
                placementService.verifyArrivalRampOpen(member, stop, demo);
            }
            // 개방 요청에서 최신 배치의 좌표와 이동 경로를 자동 재검증한다.
            if (approved) {
                var plan = approvedPlan.orElseThrow();
                placementService.verifyForRampOpen(member, plan.getId(), plan.getRevision(), demo);
            }
            if (demo) org.slf4j.LoggerFactory.getLogger(getClass()).warn(
                    "시연 가상 램프 개방: actor={}, voyageId={}, stopId={}", member, target.getVoyageId(), stop);
            target.setRampClosedAt(null);
            target.setRampClosedBy(null);
            target.setRampState("OPEN");
        } else {
            if (!"OPEN".equals(target.getRampState())) throw conflict("램프 개방 후 폐쇄해 주세요.");
            var bookings = reservations.findByVoyageId(target.getVoyageId()).stream()
                    .collect(java.util.stream.Collectors.toMap(r -> r.getId(), r -> r));
            boolean pending = vehicles.findByVoyageId(target.getVoyageId()).stream().anyMatch(v -> {
                var booking = bookings.get(v.getReservationId());
                if (booking == null) return false;
                return ("LOADED".equals(v.getStatus()) && java.util.Objects.equals(booking.getAlightingStopId(), target.getId()))
                        || ("CHECKED_IN".equals(v.getStatus()) && java.util.Objects.equals(booking.getBoardingStopId(), target.getId()));
            });
            if (pending) throw conflict("현재 기항지의 하선 및 승선 대기 차량을 먼저 처리해 주세요.");
            target.setRampState("CLOSED");
            target.setRampClosedAt(Instant.now());
            target.setRampClosedBy(member);
        }
        stops.save(target);
        events.publishEvent(new RampChanged(stop, member, "open".equals(action)));
        return Map.of("rampState", target.getRampState(), "rampFinalized", target.getRampClosedAt() != null,
                "virtualRamp", demo);
    }

    private static AdminRequestException conflict(String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, "RAMP_OPERATION_CONFLICT", message);
    }

    // 일반 항차에는 가상 램프 예외를 적용하지 않는다.
    static boolean isDemoVoyage(String reason, String number) {
        return "STERN_40_DEMO".equals(reason) || (number != null && number.startsWith("RW-DEMO"));
    }
}
