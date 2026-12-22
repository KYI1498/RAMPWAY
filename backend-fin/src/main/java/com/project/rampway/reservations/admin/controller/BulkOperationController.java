package com.project.rampway.reservations.admin.controller;

import com.project.rampway.reservations.admin.service.ShipOperationsService;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import com.project.rampway.common.exception.AdminRequestException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.security.Principal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@com.project.rampway.common.web.AdminEndpoint
@RestController
public class BulkOperationController {
    private final VehicleOperationService vehicles;
    private final ShipOperationsService passengers;

    public BulkOperationController(VehicleOperationService vehicles, ShipOperationsService passengers) {
        this.vehicles = vehicles;
        this.passengers = passengers;
    }

    public record BatchRequest(@NotNull @Positive Long voyageStopId,
            @NotNull @Size(min = 1, max = 100) List<@NotNull @Positive Long> ids,
            @NotNull UUID requestId) {}
    public record ItemResult(long id, String status, String message) {}
    public record BatchResult(List<ItemResult> results) {}

    @PostMapping("/api/admin/vehicle-batches/{operation}")
    public ResponseEntity<BatchResult> vehicleBatch(@PathVariable VehicleOperation operation,
            @Valid @RequestBody BatchRequest request, Principal actor) {
        var results = new ArrayList<ItemResult>();
        var seen = new HashSet<Long>();
        boolean stopped = false;
        for (long id : request.ids()) {
            if (!seen.add(id)) continue;
            if (stopped) { results.add(new ItemResult(id, "SKIPPED", "앞선 차량 처리 실패")); continue; }
            try {
                vehicles.complete(operation, Long.parseLong(actor.getName()), id, request.voyageStopId(),
                        "batch-" + request.requestId() + "-" + id);
                results.add(new ItemResult(id, "DONE", null));
            } catch (AdminRequestException failure) {
                results.add(new ItemResult(id, "FAILED", failure.getMessage()));
                stopped = true;
            }
        }
        return ResponseEntity.ok(new BatchResult(results));
    }

    @PostMapping("/api/admin/passenger-batches/{operation}")
    public ResponseEntity<BatchResult> passengerBatch(@PathVariable String operation,
            @Valid @RequestBody BatchRequest request, Principal actor) {
        if (!List.of("boarding", "alighting").contains(operation))
            return ResponseEntity.badRequest().build();
        var results = new ArrayList<ItemResult>();
        for (long id : new java.util.LinkedHashSet<>(request.ids())) {
            try {
                passengers.changePassenger(Long.parseLong(actor.getName()), id, request.voyageStopId(),
                        "boarding".equals(operation));
                results.add(new ItemResult(id, "DONE", null));
            } catch (AdminRequestException failure) {
                results.add(new ItemResult(id, "FAILED", failure.getMessage()));
            }
        }
        return ResponseEntity.ok(new BatchResult(results));
    }
}
