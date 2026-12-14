package com.project.rampway.operation.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.operation.dto.VehicleCompletion;
import com.project.rampway.operation.dto.VehicleProgress;
import com.project.rampway.operation.service.VehicleOperationService;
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

import static com.project.rampway.operation.domain.VehicleOperation.LOAD;
import static com.project.rampway.operation.domain.VehicleOperation.UNLOAD;

/** 담당 기항지 차량 목록과 선적·하선 완료 API를 제공합니다. */
@RestController
public class VehicleOperationController {
    private final VehicleOperationService operations;

    public VehicleOperationController(VehicleOperationService operations) {
        this.operations = operations;
    }

    @GetMapping("/api/admin/voyages/{id}/reservations")
    public ResponseEntity<AdminPage<VehicleProgress>> progress(
            @PathVariable @Positive long id, @RequestParam @Positive long voyageStopId,
            @RequestParam(defaultValue = "") @Size(max = 30) String plateNumber,
            @RequestParam(required = false) @Positive Long plateLogId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        long actorId = Long.parseLong(actor.getName());
        var pagination = PageRequest.of(page, size);
        var result = operations.progress(actorId, id, voyageStopId, plateNumber, plateLogId, pagination);
        return ResponseEntity.ok(AdminPage.from(result));
    }

    @PatchMapping("/api/reservation-vehicles/{id}/load")
    public ResponseEntity<VehicleCompletion> load(@PathVariable @Positive long id,
            @Valid @RequestBody CompletionRequest body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key, Principal actor) {
        return ResponseEntity.ok(operations.complete(LOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key));
    }

    @PatchMapping("/api/reservation-vehicles/{id}/unload")
    public ResponseEntity<VehicleCompletion> unload(@PathVariable @Positive long id,
            @Valid @RequestBody CompletionRequest body,
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key, Principal actor) {
        return ResponseEntity.ok(operations.complete(UNLOAD, Long.parseLong(actor.getName()), id, body.voyageStopId(), key));
    }

    public record CompletionRequest(@NotNull @Positive Long voyageStopId) {}
}
