package com.project.rampway.reservations.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.reservations.admin.dto.ScaleStatus;
import com.project.rampway.reservations.admin.service.ScaleStatusService;
import java.util.List;

import com.project.rampway.reservations.admin.service.FieldOperationService;
import com.project.rampway.reservations.admin.service.FieldOperationService.Action;
import com.project.rampway.reservations.admin.service.FieldOperationService.Event;
import com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest;
import com.project.rampway.reservations.admin.service.FieldOperationService.YardSummary;
import com.project.rampway.reservations.admin.service.FieldOperationService.YardVehicle;
import com.project.rampway.reservations.admin.service.VehicleOperationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
public class FieldOperationController {
    private final FieldOperationService operations;

    private final ScaleStatusService scales;
    private final VehicleOperationService vehicleOperations;

    public FieldOperationController(FieldOperationService operations, ScaleStatusService scales,
            VehicleOperationService vehicleOperations) {
        this.scales = scales;
        this.operations = operations;
        this.vehicleOperations = vehicleOperations;
    }

    // 담당 기항지에서 차량을 접수하고 선택한 번호판 기록을 연결합니다.
    @PatchMapping("/api/reservation-vehicles/{id}/check-in")
    public ResponseEntity<Event> checkIn(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.CHECK_IN, request);
    }

    // 현장 접수된 차량의 실측 중량을 기록합니다.
    @PatchMapping("/api/reservation-vehicles/{id}/weight")
    public ResponseEntity<Event> weigh(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.WEIGH, request);
    }

    // 차량을 대기장에 처음 입차시킵니다.
    @PostMapping("/api/reservation-vehicles/{id}/yard-entry")
    public ResponseEntity<Event> enterYard(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.YARD_ENTRY, request);
    }

    // 차량을 일시 출차시키고 점유 중인 장비나 자리를 해제합니다.
    @PostMapping("/api/reservation-vehicles/{id}/yard-exit")
    public ResponseEntity<Event> leaveYard(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.YARD_EXIT, request);
    }

    // 일시 출차한 차량을 대기 상태로 되돌립니다.
    @PostMapping("/api/reservation-vehicles/{id}/reentry")
    public ResponseEntity<Event> reenterYard(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.REENTRY, request);
    }

    // 담당 기항지의 사용 가능한 계근대를 차량에 배정합니다.
    @PostMapping("/api/reservation-vehicles/{id}/scale-assignment")
    public ResponseEntity<Event> assignScale(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.SCALE_ASSIGN, request);
    }

    // 차량에 연결된 계근대 배정을 해제합니다.
    @PostMapping("/api/reservation-vehicles/{id}/scale-release")
    public ResponseEntity<Event> releaseScale(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return perform(actor, id, key, Action.SCALE_RELEASE, request);
    }

    // 담당 기항지의 대기·일시 출차 차량과 대기장·계근기 코드를 조회한다.
    @GetMapping("/api/voyage-stops/{id}/yard")
    public ResponseEntity<YardSummary> yard(
            @PathVariable @Positive long id,
            Principal actor,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(operations.yard(actorId(actor), id, page, size));
    }

    // 대기 차량에 항구 설정의 대기장 자리를 배정한다.
    // 항구 잠금으로 중복 점유를 검사한다.
    @PatchMapping("/api/reservation-vehicles/{id}/yard-space")
    public ResponseEntity<YardVehicle> assignYardSpace(
            @PathVariable @Positive long id,
            @Valid @RequestBody YardSpace request,
            Principal actor) {
        return ResponseEntity.ok(
                operations.assignYardSpace(
                        actorId(actor), id, request.voyageStopId(), request.code()));
    }

    // 현장 관리자가 승선하지 않은 접수 차량을 명시적으로 미탑승 처리한다.
    @PatchMapping("/api/admin/reservation-vehicles/{id}/no-show")
    public ResponseEntity<Void> markNoShow(
            @PathVariable @Positive long id,
            @Valid @RequestBody CompletionRequest request,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        vehicleOperations.fieldNoShow(actorId(actor), id, request.voyageStopId(), key);
        return ResponseEntity.noContent().build();
    }

    private ResponseEntity<Event> perform(
            Principal actor, long id, String key, Action action, VehicleRequest request) {
        return ResponseEntity.ok(operations.perform(actorId(actor), id, key, action, request));
    }

    private long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
    }

    public record YardSpace(@NotNull @Positive Long voyageStopId, @Size(max = 50) String code) {}

    public record CompletionRequest(@NotNull @Positive Long voyageStopId) {}

    // 기항지 접근 권한을 검사하고 담당 계근기 현황을 조회한다.
    @GetMapping("/api/voyage-stops/{id}/scales")
    public ResponseEntity<List<ScaleStatus>> listScales(
            @PathVariable @Positive long id, Principal actor) {
        return noStore(scales.list(Long.parseLong(actor.getName()), id));
    }
}
