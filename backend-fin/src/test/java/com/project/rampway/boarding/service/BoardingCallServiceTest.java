package com.project.rampway.boarding.service;

import com.project.rampway.boarding.dto.BoardingCallDto.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BoardingCallServiceTest {
    private final AdminScopeService scope = mock(AdminScopeService.class);
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final PlacementPlanRepository plans = mock(PlacementPlanRepository.class);
    private final VehiclePlacementRepository placements = mock(VehiclePlacementRepository.class);
    private final VoyageStop stop = mock(VoyageStop.class);
    private final BoardingCallService calls =
            new BoardingCallService(scope, stops, plans, placements, mock(StopAssignmentRepository.class),
                    mock(com.project.rampway.plates.repository.PlateLogRepository.class),
                    mock(com.project.rampway.voyages.service.OperationalVoyageGuard.class));

    @BeforeEach
    void openStop() {
        when(scope.role(7)).thenReturn(AdminRole.VESSEL_MANAGER);
        when(stops.findById(10L)).thenReturn(Optional.of(stop));
        when(stop.getStatus()).thenReturn("BOARDING");
        when(stop.getBoardingAllowed()).thenReturn(true);
        when(stop.getActualArrivalAt()).thenReturn(Instant.EPOCH);
        when(stop.getRampState()).thenReturn("OPEN");
    }

    @Test
    void repeatsReturnTheSameCallAndAStaleSkipCannotSkipTheNextVehicle() {
        var plan = mock(PlacementPlan.class);
        when(plan.getId()).thenReturn(99L);
        when(plan.getStatus()).thenReturn("APPROVED");
        when(plan.getExecutionMode()).thenReturn("FINAL");
        when(plans.findByVoyageStopIdOrderByVersionDesc(10L)).thenReturn(List.of(plan));
        var orderedByIdInsteadOfLoadingOrder = List.of(vehicle(42, 2), vehicle(41, 1));
        when(placements.findByPlacementPlanId(99L)).thenReturn(orderedByIdInsteadOfLoadingOrder);

        var first = calls.call(7, 10, "next", null).current();
        assertEquals(41L, first.vehicleId());
        assertEquals(first, calls.call(7, 10, "next", null).current());
        assertEquals(42L, calls.call(7, 10, "skip", 41L).current().vehicleId());
        assertThrows(AdminRequestException.class, () -> calls.call(7, 10, "skip", 41L));
        assertEquals(42L, calls.current(7, 10).current().vehicleId());
        assertNull(calls.call(7, 10, "skip", 42L).current());
    }

    @Test
    void guidanceShowsNextReadyVehicleWithoutAdvancingTheCall() {
        var plan = mock(PlacementPlan.class);
        when(plan.getId()).thenReturn(99L);
        when(plan.getStatus()).thenReturn("APPROVED");
        when(plan.getExecutionMode()).thenReturn("FINAL");
        when(plans.findByVoyageStopIdOrderByVersionDesc(10L)).thenReturn(List.of(plan));
        var vehicles = List.of(vehicle(42, 2), vehicle(41, 1));
        when(placements.findByPlacementPlanId(99L)).thenReturn(vehicles);

        var current = calls.call(7, 10, "next", null).current();
        assertEquals(42L, calls.nextForGuidance(10, current).vehicleId());
        assertEquals(41L, calls.currentForGuidance(10).current().vehicleId());
        assertNull(calls.nextForGuidance(10, null));
    }

    @Test
    void closedRampCannotBeginACall() {
        when(stop.getRampState()).thenReturn("CLOSED");
        assertNull(calls.current(7, 10).current());
        assertThrows(AdminRequestException.class, () -> calls.call(7, 10, "next", null));
        verify(plans, never()).findByVoyageStopIdOrderByVersionDesc(10L);
    }

    @Test
    void openRampArmsTheFirstCallAndAdvanceWaitsForFieldConfirmationAfterThreeCalls() {
        var plan = mock(PlacementPlan.class);
        when(plan.getId()).thenReturn(99L);
        when(plan.getStatus()).thenReturn("APPROVED");
        when(plan.getExecutionMode()).thenReturn("FINAL");
        when(plans.findByVoyageStopIdOrderByVersionDesc(10L)).thenReturn(List.of(plan));
        var first = vehicle(41, 1);
        var second = vehicle(42, 2);
        var firstVehicle = first.getReservationVehicleIdReference();
        when(firstVehicle.getStatus()).thenReturn("RESERVED");
        when(placements.findByPlacementPlanId(99L)).thenReturn(List.of(second, first));

        calls.rampChanged(new RampChanged(10, 7, true));
        calls.tick();
        assertNull(calls.current(7, 10).current());
        when(firstVehicle.getStatus()).thenReturn("CHECKED_IN");
        calls.tick();
        var current = calls.current(7, 10).current();
        assertEquals(41L, current.vehicleId());
        assertEquals(BoardingCallPhase.CALLED, current.phase());
        for (var phase : List.of(BoardingCallPhase.REMINDER_1, BoardingCallPhase.REMINDER_2,
                BoardingCallPhase.NO_SHOW_ALERTED)) {
            calls.tick(current.nextAt());
            current = calls.current(7, 10).current();
            assertEquals(phase, current.phase());
        }
        assertNull(current.nextAt());
    }

    private VehiclePlacement vehicle(long id, int order) {
        var placement = mock(VehiclePlacement.class);
        var vehicle = mock(ReservationVehicle.class);
        var reservation = mock(Reservation.class);
        when(placement.getReservationVehicleId()).thenReturn(id);
        when(placement.getReservationVehicleIdReference()).thenReturn(vehicle);
        when(placement.getLoadingOrder()).thenReturn(order);
        when(vehicle.getId()).thenReturn(id);
        when(vehicle.getReservationIdReference()).thenReturn(reservation);
        when(vehicle.getStatus()).thenReturn("CHECKED_IN");
        when(vehicle.getActualWeightKg()).thenReturn(BigDecimal.ONE);
        when(reservation.getStatus()).thenReturn("CONFIRMED");
        when(reservation.getBoardingStopId()).thenReturn(10L);
        return placement;
    }
}
