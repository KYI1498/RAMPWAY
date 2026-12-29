package com.project.rampway.reservations.admin.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.reservations.admin.dto.VehicleCompletion;
import com.project.rampway.security.Role;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class VesselManagerLoadTest {
    private final MemberRepository members = mock(MemberRepository.class);
    private final VehicleOperationQueries operations = mock(VehicleOperationQueries.class);
    private final LiveUnloadPathService unloadPaths = mock(LiveUnloadPathService.class);
    private final VehicleOperationService service =
            new VehicleOperationService(members, operations, mock(AdminScopeService.class),
                    mock(com.project.rampway.voyages.service.OperationalVoyageGuard.class),
                    unloadPaths, mock(com.project.rampway.placement.admin.service.RampTransitGuard.class));

    @BeforeEach
    void assignedVesselManagerAndCheckedInVehicle() {
        var member = mock(Member.class);
        when(member.getStatus()).thenReturn("ACTIVE");
        when(member.getRole()).thenReturn(Role.VESSEL_MANAGER);
        when(members.lockById(7L)).thenReturn(Optional.of(member));
        var target = new VehicleOperationQueries.VehicleTarget(
                2, "CHECKED_IN", "CONFIRMED", "BOARDING", 10, 11, BigDecimal.ONE, "IN_YARD");
        when(operations.findAssignedTarget(7, 41, true, false)).thenReturn(Optional.of(target));
        when(operations.lockStop(10)).thenReturn(new VehicleOperationQueries.Stop("BOARDING", true, true, true));
    }

    @Test
    void completesLoadWithAnOpenRampAndApprovedPlacement() {
        when(operations.rampState(10)).thenReturn("OPEN");
        when(operations.approvedPlan(10, 41)).thenReturn(Optional.of(99L));
        var loaded = new VehicleCompletion(20, 41, 2, 10, "LOADED", OffsetDateTime.now());
        when(operations.record(VehicleOperation.LOAD, 7, 41, 2, 10, 99L, "load-41", "CHECKED_IN", null))
                .thenReturn(Optional.of(loaded));

        assertEquals("LOADED", service.complete(VehicleOperation.LOAD, 7, 41, 10, "load-41").status());
        verify(operations).update(VehicleOperation.LOAD, loaded);
    }

    @Test
    void closedRampRejectsTheExistingLoadAction() {
        when(operations.rampState(10)).thenReturn("CLOSED");
        assertEquals("RAMP_CLOSED", assertThrows(AdminRequestException.class,
                () -> service.complete(VehicleOperation.LOAD, 7, 41, 10, "load-41")).code());
    }

    @Test void blockedUnloadDoesNotRecordOrChangeVehicleState() {
        var target = new VehicleOperationQueries.VehicleTarget(
                2, "LOADED", "CONFIRMED", "BOARDING", 10, 11, BigDecimal.ONE, "IN_YARD");
        when(operations.findAssignedTarget(7, 41, true, false)).thenReturn(Optional.of(target));
        when(operations.lockStop(11)).thenReturn(new VehicleOperationQueries.Stop("ARRIVED", true, true, true));
        when(operations.rampState(11)).thenReturn("OPEN");
        doThrow(new AdminRequestException(org.springframework.http.HttpStatus.CONFLICT,
                "UNLOAD_PATH_BLOCKED", "blocked")).when(unloadPaths).verify(2, 11, 41);
        assertEquals("UNLOAD_PATH_BLOCKED", assertThrows(AdminRequestException.class,
                () -> service.complete(VehicleOperation.UNLOAD, 7, 41, 11, "unload-41")).code());
        verify(operations, never()).record(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.nullable(tools.jackson.databind.JsonNode.class));
    }
}
