package com.project.rampway.reservations.admin.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.reservations.admin.service.ShipOperationsService;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class BulkUnloadRetryTest {
    @Test void failedBatchSkipsLaterVehiclesAndRetryProcessesOnlyRemaining() {
        var service = mock(VehicleOperationService.class);
        var remaining = new LinkedHashSet<>(List.of(101L, 102L, 103L));
        var failOnce = new boolean[] { true };
        when(service.complete(eq(VehicleOperation.UNLOAD), eq(7L), anyLong(), eq(9L), anyString()))
                .thenAnswer(call -> {
                    long id = call.getArgument(2);
                    if (id == 102 && failOnce[0]) {
                        failOnce[0] = false;
                        throw new AdminRequestException(HttpStatus.CONFLICT, "UNLOAD_PATH_BLOCKED", "blocked");
                    }
                    assertTrue(remaining.remove(id));
                    return null;
                });
        var controller = new BulkOperationController(service, mock(ShipOperationsService.class));
        java.security.Principal actor = () -> "7";
        var first = controller.vehicleBatch(VehicleOperation.UNLOAD,
                new BulkOperationController.BatchRequest(9L, List.of(101L, 102L, 103L), UUID.randomUUID()), actor).getBody();
        assertNotNull(first);
        assertEquals(List.of("DONE", "FAILED", "SKIPPED"), first.results().stream().map(r -> r.status()).toList());
        assertEquals(List.of(102L, 103L), List.copyOf(remaining));
        var retry = controller.vehicleBatch(VehicleOperation.UNLOAD,
                new BulkOperationController.BatchRequest(9L, List.copyOf(remaining), UUID.randomUUID()), actor).getBody();
        assertNotNull(retry);
        assertEquals(List.of("DONE", "DONE"), retry.results().stream().map(r -> r.status()).toList());
        assertTrue(remaining.isEmpty());
        verify(service, times(1)).complete(eq(VehicleOperation.UNLOAD), eq(7L), eq(101L), eq(9L), anyString());
    }
}
