package com.project.rampway.reservations.controller;

import com.project.rampway.reservations.service.ReservationAvailabilityQueryService;
import com.project.rampway.voyages.dto.VoyageDtos;
import jakarta.validation.Valid;
import com.project.rampway.reservations.service.ReservationSpacePolicy;
import com.project.rampway.security.SessionPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 고객이 선택한 구간의 예약 수용량을 조회한다.
@RestController
@RequestMapping("/api/reservations")
public class ReservationAvailabilityRestController {

    private final ReservationAvailabilityQueryService availabilityService;

    private final ReservationSpacePolicy spacePolicy;

    public ReservationAvailabilityRestController(ReservationAvailabilityQueryService availabilityService,
                                                  ReservationSpacePolicy spacePolicy) {
        this.availabilityService = availabilityService;
        this.spacePolicy = spacePolicy;
    }

    // 구간별 사전 판단이며 좌석이나 차량 공간을 확보하지 않는다.
    @PostMapping("/availability")
    public VoyageDtos.Availability check(@Valid @RequestBody VoyageDtos.AvailabilityRequest request,
                                      @AuthenticationPrincipal SessionPrincipal actor) {
        var available = availabilityService.getAvailability(request);
        var context = spacePolicy.inspect(actor, request, available);
        if (context == null) return available;
        var preview = new VoyageDtos.PreviewContext(context.allowedSpacePools(), context.segmentRevisions(), context.inputFingerprint());
        boolean fits = !preview.allowedSpacePools().isEmpty();
        return new VoyageDtos.Availability(available.voyageId(), available.boardingStopId(), available.alightingStopId(),
                fits, available.remainingPassengers(), available.remainingVehicles(), available.remainingVehicleWeightKg(),
                null, available.segments(), context.failedSegmentId(),
                fits ? null : (context.failureReason() == null ? "VEHICLE_SPACE_UNAVAILABLE" : context.failureReason()),
                context.inputFingerprint() == null ? null : preview);
    }
}
