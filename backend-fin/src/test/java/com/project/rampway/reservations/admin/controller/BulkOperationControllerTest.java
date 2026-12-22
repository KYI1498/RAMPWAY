package com.project.rampway.reservations.admin.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.reservations.admin.service.*;
import java.security.Principal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class BulkOperationControllerTest {
    @Test
    void vehicleBatchStopsAfterFailure() {
        var vehicles = mock(VehicleOperationService.class);
        var controller = new BulkOperationController(vehicles, mock(ShipOperationsService.class));
        var request = new BulkOperationController.BatchRequest(5L, List.of(1L, 2L, 3L), UUID.randomUUID());
        when(vehicles.complete(eq(VehicleOperation.LOAD), eq(9L), eq(2L), eq(5L), anyString()))
            .thenThrow(new AdminRequestException(HttpStatus.CONFLICT, "TEST", "처리 불가"));
        var result = controller.vehicleBatch(VehicleOperation.LOAD, request, (Principal) () -> "9").getBody();
        assertNotNull(result);
        assertEquals(List.of("DONE", "FAILED", "SKIPPED"), result.results().stream()
            .map(BulkOperationController.ItemResult::status).toList());
        verify(vehicles, never()).complete(eq(VehicleOperation.LOAD), eq(9L), eq(3L), eq(5L), anyString());
    }

    @Test
    void passengerBatchProcessesEachIdOnce() {
        var passengers = mock(ShipOperationsService.class);
        var controller = new BulkOperationController(mock(VehicleOperationService.class), passengers);
        var request = new BulkOperationController.BatchRequest(5L, List.of(1L, 1L, 2L), UUID.randomUUID());
        var result = controller.passengerBatch("alighting", request, (Principal) () -> "9").getBody();
        assertNotNull(result);
        assertEquals(2, result.results().size());
        verify(passengers, times(1)).changePassenger(9, 1, 5, false);
        verify(passengers, times(1)).changePassenger(9, 2, 5, false);
    }
}
