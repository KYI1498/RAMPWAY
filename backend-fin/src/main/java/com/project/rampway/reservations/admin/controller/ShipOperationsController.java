package com.project.rampway.reservations.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.reservations.admin.service.FieldOperationService;
import com.project.rampway.reservations.admin.service.ShipOperationsService;
import com.project.rampway.reservations.admin.service.ShipOperationsService.CurrentPosition;
import com.project.rampway.reservations.admin.service.ShipOperationsService.OperationEvent;
import com.project.rampway.reservations.admin.service.ShipOperationsService.PassengerProgress;
import com.project.rampway.reservations.admin.service.ShipOperationsService.PassengerQueue;
import com.project.rampway.reservations.admin.service.ShipOperationsService.PositionRequest;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
public class ShipOperationsController {
    private final ShipOperationsService ships;
    private final FieldOperationService field;

    public ShipOperationsController(ShipOperationsService ships, FieldOperationService field) {
        this.ships = ships;
        this.field = field;
    }

    // 담당 기항지의 승객을 승선 대기·미승선·승선 완료 상태로 구분한다.
    @GetMapping("/api/admin/voyages/{id}/passengers")
    public ResponseEntity<AdminPage<PassengerProgress>> passengers(
            Principal actor,
            @PathVariable @Positive long id,
            @RequestParam @Positive long voyageStopId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "ALL") PassengerQueue queue,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(
                ships.passengers(actorId(actor), id, voyageStopId, queue, page, size));
    }

    // 예약 기항지와 실제 입항·승하선 가능 상태를 검사해 승객 상태와 이벤트를 저장한다.
    // 이미 처리한 작업은 재사용한다.
    @PatchMapping("/api/passengers/{id}/boarding")
    public ResponseEntity<OperationEvent> board(
            Principal actor,
            @PathVariable @Positive long id,
            @Valid @RequestBody StopRequest request) {
        return ResponseEntity.ok(
                ships.changePassenger(actorId(actor), id, request.voyageStopId(), true));
    }

    // 예약 기항지와 실제 입항·승하선 가능 상태를 검사해 승객 상태와 이벤트를 저장한다.
    // 이미 처리한 작업은 재사용한다.
    @PatchMapping("/api/passengers/{id}/alighting")
    public ResponseEntity<OperationEvent> alight(
            Principal actor,
            @PathVariable @Positive long id,
            @Valid @RequestBody StopRequest request) {
        return ResponseEntity.ok(
                ships.changePassenger(actorId(actor), id, request.voyageStopId(), false));
    }

    // 선박 담당자는 담당 선박의 승객 이력을, 현장 담당자는 지정한 기항지의 이력만 조회한다.
    @GetMapping("/api/passengers/{id}/events")
    public ResponseEntity<List<OperationEvent>> passengerEvents(
            Principal actor,
            @PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long voyageStopId) {
        return ResponseEntity.ok(ships.passengerEvents(actorId(actor), id, voyageStopId));
    }

    // 담당 선박 차량의 운영 이력을 최신 순으로 조회한다.
    @GetMapping("/api/reservation-vehicles/{id}/events")
    public ResponseEntity<?> vehicleEvents(
            Authentication actor,
            @PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long voyageStopId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        if (actor.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_FIELD_MANAGER".equals(authority.getAuthority()))) {
            if (voyageStopId == null) {
                throw new AdminRequestException(
                        HttpStatus.BAD_REQUEST, "VOYAGE_STOP_REQUIRED", "조회할 기항지 ID를 입력해 주세요.");
            }
            return ResponseEntity.ok(
                    field.vehicleEvents(actorId(actor), id, voyageStopId, page, size));
        }
        return ResponseEntity.ok(ships.vehicleEvents(actorId(actor), id, page, size));
    }

    // 담당 선박 차량의 실제 좌표를 조회한다.
    // 배치안의 계획 좌표와 구분한다.
    @GetMapping("/api/reservation-vehicles/{id}/actual-positions")
    public ResponseEntity<CurrentPosition> position(
            Principal actor, @PathVariable @Positive long id) {
        return ResponseEntity.ok(ships.position(actorId(actor), id));
    }

    // 현재 입항한 선박의 LOADED 차량만 실제 좌표를 변경한다.
    // 갑판·좌표·요청 키를 검증하고 변경 전후 위치를 이력에 남긴다.
    @PostMapping("/api/reservation-vehicles/{id}/actual-positions")
    public ResponseEntity<OperationEvent> recordPosition(
            Principal actor,
            @PathVariable @Positive long id,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            @Valid @RequestBody PositionRequest request) {
        return ResponseEntity.ok(ships.recordPosition(actorId(actor), id, key, request));
    }

    private static long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
    }

    public record StopRequest(@NotNull @Positive Long voyageStopId) {}
}
