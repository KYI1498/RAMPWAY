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

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
public class VehicleOperationController {
    private final VehicleOperationService operations;

    public VehicleOperationController(VehicleOperationService operations) {
        this.operations = operations;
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
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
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
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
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
            @Valid @RequestBody CompletionRequest body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return ResponseEntity.ok(
                operations.complete(
                        LOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key));
    }

    // 선박 배정·현재 입항·차량 상태를 확인해 선적·하선을 완료한다.
    // 선적에는 계근·승인 배치가 필요하며 같은 요청 키는 기존 결과를 반환한다.
    @PatchMapping("/api/reservation-vehicles/{id}/unload")
    public ResponseEntity<VehicleCompletion> unload(
            @PathVariable @Positive long id,
            @Valid @RequestBody CompletionRequest body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        return ResponseEntity.ok(
                operations.complete(
                        UNLOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key));
    }

    public record CompletionRequest(@NotNull @Positive Long voyageStopId) {}

    @PatchMapping("/api/reservation-vehicles/{id}/no-show")
    public ResponseEntity<Void> noShow(
            @PathVariable @Positive long id, @Valid @RequestBody CompletionRequest body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            Principal actor) {
        operations.noShow(Long.parseLong(actor.getName()), id, body.voyageStopId(), key);
        return ResponseEntity.noContent().build();
    }
}
