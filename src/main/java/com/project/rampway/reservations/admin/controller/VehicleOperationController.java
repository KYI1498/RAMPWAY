package com.project.rampway.reservations.admin.controller;

import static com.project.rampway.reservations.admin.service.VehicleOperation.LOAD;
import static com.project.rampway.reservations.admin.service.VehicleOperation.UNLOAD;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.reservations.admin.entity.BookingChannel;
import com.project.rampway.reservations.admin.dto.BookingOverview;
import com.project.rampway.reservations.admin.dto.VehicleCompletion;
import com.project.rampway.reservations.admin.dto.VehicleProgress;
import com.project.rampway.reservations.admin.service.VehicleOperationQueries.VehicleQueue;
import com.project.rampway.reservations.admin.service.VehicleOperationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

import com.project.rampway.reservations.admin.service.FieldOperationService;
import com.project.rampway.reservations.admin.service.FieldOperationService.Action;
import com.project.rampway.reservations.admin.service.FieldOperationService.Event;
import com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest;
import com.project.rampway.reservations.admin.service.FieldOperationService.YardVehicle;
import com.project.rampway.reservations.admin.service.ShipOperationsService;
import com.project.rampway.reservations.admin.service.ShipOperationsService.CurrentPosition;
import com.project.rampway.reservations.admin.service.ShipOperationsService.OperationEvent;
import com.project.rampway.reservations.admin.service.ShipOperationsService.PositionRequest;
import com.project.rampway.reservations.admin.dto.VehicleCompletion.YardSpace;
import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.security.core.Authentication;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import java.util.List;


// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
public class VehicleOperationController {
    private final VehicleOperationService operations;
    private final FieldOperationService field;
    private final ShipOperationsService ships;
    private final com.project.rampway.boarding.service.BoardingCallService calls;

    public VehicleOperationController(VehicleOperationService operations,com.project.rampway.boarding.service.BoardingCallService calls, FieldOperationService field, ShipOperationsService ships) {
        this.operations = operations;
        this.calls = calls; this.field=field; this.ships=ships;
    }

    // 담당 기항지의 차량 진행 상태를 번호판 또는 인식 로그로 조회한다.
    // 접수·계근 대기 목록을 구분한다.
    @GetMapping("/api/admin/voyages/{id}/reservations")
    public ResponseEntity<AdminPage<VehicleProgress>> progress(
            @PathVariable @Positive long id,
            @RequestParam @Positive long voyageStopId,
            @RequestParam(defaultValue = "") @Size(max = 30) String plateNumber,
            @RequestParam(required = false) @Positive Long plateLogId,
            @RequestParam(defaultValue = "ALL") VehicleQueue queue,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        long actorId = Long.parseLong(actor.getName());
        var pagination = PageRequest.of(page, size);
        var result =
                operations.progress(
                        actorId, id, voyageStopId, plateNumber, plateLogId, queue, pagination);
        return ResponseEntity.ok(AdminPage.from(result));
    }

    // 운항의 온라인·현장 예약 목록과 채널별 건수를 조회한다.
    // 운영 관리자는 담당 기항지를 지정해야 한다.
    @GetMapping(path = "/api/admin/voyages/{id}/reservations", params = "view=BOOKINGS")
    public ResponseEntity<BookingOverview> bookings(
            @PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long voyageStopId,
            @RequestParam(required = false) BookingChannel bookingChannel,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        var result =
                operations.bookings(
                        Long.parseLong(actor.getName()),
                        id,
                        voyageStopId,
                        bookingChannel,
                        PageRequest.of(page, size));
        return ResponseEntity.ok(result);
    }

    // 선박 배정·현재 입항·차량 상태를 확인해 선적·하선을 완료한다.
    // 선적에는 계근·승인 배치가 필요하며 같은 요청 키는 기존 결과를 반환한다.
    @PatchMapping("/api/reservation-vehicles/{id}/load")
    public ResponseEntity<VehicleCompletion> load(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleCompletion.Request body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return ResponseEntity.ok(
                calls.complete(
                        LOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key, body.plateLogId()));
    }

    // 선박 배정·현재 입항·차량 상태를 확인해 선적·하선을 완료한다.
    // 선적에는 계근·승인 배치가 필요하며 같은 요청 키는 기존 결과를 반환한다.
    @PatchMapping("/api/reservation-vehicles/{id}/unload")
    public ResponseEntity<VehicleCompletion> unload(
            @PathVariable @Positive long id,
            @Valid @RequestBody VehicleCompletion.Request body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return ResponseEntity.ok(
                calls.complete(
                        UNLOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key, body.plateLogId()));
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

    // 대기 차량에 항구 설정의 대기장 자리를 배정한다.
    // 항구 잠금으로 중복 점유를 검사한다.
    @PatchMapping("/api/reservation-vehicles/{id}/yard-space")
    public ResponseEntity<YardVehicle> assignYardSpace(
            @PathVariable @Positive long id,
            @Valid @RequestBody YardSpace request,
            Principal actor) {
        return ResponseEntity.ok(
                field.assignYardSpace(
                        actorId(actor), id, request.voyageStopId(), request.code()));
    }

    private ResponseEntity<Event> perform(
            Principal actor, long id, String key, Action action, VehicleRequest request) {
        return ResponseEntity.ok(field.perform(actorId(actor), id, key, action, request));
    }

    private static long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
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

}
