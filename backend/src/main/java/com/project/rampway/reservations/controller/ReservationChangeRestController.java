package com.project.rampway.reservations.controller;

import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.reservations.dto.ReservationChangeDtos;
import com.project.rampway.reservations.service.ReservationChangeService;
import com.project.rampway.reservations.service.ReservationVehicleChangeService;
import com.project.rampway.reservations.service.PassengerReductionService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 회원 본인 또는 해당 비회원 예약의 변경과 차액 주문을 받는다.
@RestController
@RequestMapping("/api/reservations/{id}")
public class ReservationChangeRestController {
    private final ReservationChangeService changes;
    private final PassengerReductionService reductions;
    private final ReservationVehicleChangeService vehicleChanges;
    private final com.project.rampway.reservations.service.ReservationScheduleChangeService schedules;

    public ReservationChangeRestController(ReservationChangeService changes,
            com.project.rampway.reservations.service.ReservationScheduleChangeService schedules, PassengerReductionService reductions, ReservationVehicleChangeService vehicleChanges) {
        this.changes = changes;
        this.schedules = schedules;
        this.reductions = reductions;
        this.vehicleChanges = vehicleChanges;
    }

    // 동일 요청 키로 안전하게 결과를 재조회할 수 있게 한다.
    @PostMapping("/changes")
    public ResponseEntity<ReservationChangeDtos.Result> request(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable Long id, @RequestHeader("Idempotency-Key") UUID changeId,
            @Valid @RequestBody ReservationChangeDtos.Change request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(changes.request(actor, id, changeId, request));
    }

    // 같은 변경에는 차액 결제 주문을 한 건만 발급한다.
    @PostMapping("/additional-payments")
    public ResponseEntity<PaymentDtos.Order> start(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable Long id, @Valid @RequestBody ReservationChangeDtos.Pay request) {
        var result = changes.startPayment(actor, id, request.changeId());
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(result.order());
    }
    // 결제액이 같은 여객 편도의 항차를 변경한다.
    @PostMapping("/changes/schedule")
    public ResponseEntity<com.project.rampway.reservations.service.ReservationScheduleChangeService.Result> move(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody com.project.rampway.reservations.dto.ReservationDtos.LegSelection destination) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schedules.move(actor, id, destination));
    }
    // 여객 취소와 환불 접수가 성공해야 좌석을 해제한다.
    @PostMapping("/changes/passenger-reduction")
    public ResponseEntity<PassengerReductionService.Result> reduce(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestHeader("Idempotency-Key") UUID requestId,
            @Valid @RequestBody PassengerReductionService.Request request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(reductions.reduce(actor, id, requestId, request));
    }
    // 새 항차의 차액을 서버가 계산하고, 양수면 기존 추가 결제 경로에 연결한다.
    @PostMapping("/changes/schedule/priced")
    public ResponseEntity<ReservationChangeDtos.Result> requestPricedMove(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestHeader("Idempotency-Key") UUID changeId,
            @Valid @RequestBody com.project.rampway.reservations.dto.ReservationDtos.LegSelection destination) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schedules.requestPricedMove(actor, id, changeId, destination));
    }
    // AI가 공통 DB에서 읽을 차량 교체 입력을 준비한다.
    @PostMapping("/changes/vehicle/preview")
    public ReservationVehicleChangeService.Preview previewVehicle(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody ReservationVehicleChangeService.VehicleInput request) {
        return vehicleChanges.prepare(actor, id, request);
    }

    // AI 판정 ID를 받아 최신 점유와 일치하면 교체를 반영한다.
    @PostMapping("/changes/vehicle")
    public ReservationVehicleChangeService.Result changeVehicle(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody ReservationVehicleChangeService.Confirm request) {
        return vehicleChanges.confirm(actor, id, request);
    }
    // 차량과 여객 정보를 서버에서 읽어 동일한 변경 검증 입력을 Vue에 반환한다.
    @PostMapping("/changes/schedule/vehicle/preview")
    public ResponseEntity<com.project.rampway.reservations.service.ReservationScheduleChangeService.VehicleSchedulePreview> previewVehicleSchedule(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody com.project.rampway.reservations.dto.ReservationDtos.LegSelection destination) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schedules.previewVehicleSchedule(actor, id, destination));
    }

    // 새 항차의 공통 DB 판정 ID와 함께 차량 동반 편도의 차액을 계산한다.
    @PostMapping("/changes/schedule/vehicle")
    public ResponseEntity<ReservationChangeDtos.Result> requestVehicleSchedule(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody VehicleScheduleRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(schedules.requestPricedMove(actor, id, key, request.destination(), request.previewId()));
    }

    public record VehicleScheduleRequest(
            @jakarta.validation.constraints.NotNull @Valid
            com.project.rampway.reservations.dto.ReservationDtos.LegSelection destination,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 128)
            @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]+") String previewId) {}
}
