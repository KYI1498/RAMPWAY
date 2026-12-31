package com.project.rampway.reservations.restController;

import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.CustomerPlacementPreviewService;
import com.project.rampway.reservations.service.BatchVehicleBookingService;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.security.Role;
import com.project.rampway.common.exception.ApiException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/**
 * 차량 배치 사전 판정 API. 이 단계는 예약·결제를 생성하지 않는다.
 * 프런트는 성공한 previewId를 원래 입력과 함께 예약 생성/변경 API에 전달한다.
 * 판정 후에도 다른 예약이나 마감 시각에 따라 최종 저장이 거절될 수 있다.
 */
@RestController
@RequestMapping("/api/reservations")
public class CustomerPlacementPreviewController {
    private final CustomerPlacementPreviewService previews;
    private final BatchVehicleBookingService batches;

    public CustomerPlacementPreviewController(CustomerPlacementPreviewService previews, BatchVehicleBookingService batches) {
        this.previews = previews;
        this.batches = batches;
    }

    /**
     * 온라인 다중 차량: leg + 승객 수(passengers) + 차량 배열(vehicles, 최대 10대)을 전달한다.
     * 응답 previewId는 차량 전체에 대한 하나의 판정이며 10분 동안 유효하고 한 번만 사용한다.
     * 차량·운전자·승객 수·구간·인증 세션이 달라지면 같은 판정을 재사용하지 말고 다시 요청한다.
     * 여유 공간/차종 한도 초과는 HTTP 오류로도 반환되므로 available 값만 확인해서는 안 된다.
     */
    @PostMapping("/placement-preview/batch")
    public ReservationDtos.PlacementPreview batchPreview(
            @AuthenticationPrincipal SessionPrincipal actor,
            @RequestBody ReservationDtos.BatchPlacementPreviewRequest request) {
        return batches.preview(previewActor(actor), request);
    }

    // 단일 차량 및 기존 예약의 교체/일정 변경용이다. kind에 따라 서버가 기존 예약 입력을 다시 확인한다.
    @PostMapping("/placement-preview")
    public ReservationDtos.PlacementPreview preview(@AuthenticationPrincipal SessionPrincipal actor,
            @RequestBody ReservationDtos.PlacementPreviewRequest request) {
        SessionPrincipal viewer = previewActor(actor);
        // 익명 조회로 기존 예약이나 등록 차량에 접근할 수 없다.
        if ("PREVIEW".equals(viewer.guestPurpose()) && (!"BOOKING".equals(request.kind())
                || request.reservationId() != null || request.savedVehicleId() != null)) throw ApiException.forbidden();
        if (("MANAGE".equals(viewer.guestPurpose()) && "BOOKING".equals(request.kind()))
                || ("CREATE".equals(viewer.guestPurpose()) && !"BOOKING".equals(request.kind()))) throw ApiException.forbidden();
        return previews.preview(viewer, request);
    }

    // 익명 미리보기 전용 주체는 로그인 세션이 아니며 보호 공간 자격을 얻지 못한다.
    private SessionPrincipal previewActor(SessionPrincipal actor) {
        if (actor == null) return new SessionPrincipal(null, null, Role.GUEST, "PREVIEW", null, null);
        if (actor.role() == Role.USER || (actor.role() == Role.GUEST
                && ("CREATE".equals(actor.guestPurpose()) || "MANAGE".equals(actor.guestPurpose())))) return actor;
        throw ApiException.forbidden();
    }
}
