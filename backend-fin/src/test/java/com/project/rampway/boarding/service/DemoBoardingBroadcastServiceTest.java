package com.project.rampway.boarding.service;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.AdminRole;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoBoardingBroadcastServiceTest {
    private final AdminScopeService scope = mock(AdminScopeService.class);
    private final ReservationVehicleRepository vehicles = mock(ReservationVehicleRepository.class);
    private final DemoBoardingBroadcastService service = new DemoBoardingBroadcastService(scope, vehicles,
            mock(com.project.rampway.voyages.service.DemoVoyageGuard.class));

    @Test
    void unauthorizedManagerCannotBroadcast() {
        when(scope.role(7)).thenReturn(AdminRole.FIELD_MANAGER);
        assertThrows(RuntimeException.class, () -> service.publish(7, 10, "missing", 41));
        verifyNoInteractions(vehicles);
    }

    @Test
    void broadcastsBackendPreviewOrderWithoutUpdatingVehicles() {
        when(scope.role(7)).thenReturn(AdminRole.VESSEL_MANAGER);
        var rows = new ObjectMapper().createArrayNode();
        rows.addObject().put("reservationVehicleId", 42).put("loadingOrder", 2);
        rows.addObject().put("reservationVehicleId", 41).put("loadingOrder", 1);
        rows.addObject().put("reservationVehicleId", 43).put("loadingOrder", 3);
        String preview = service.register(7, 10, rows);
        var first = vehicle(41, 10);
        var second = vehicle(42, 10);
        var other = vehicle(43, 11);
        when(vehicles.findAllById(any())).thenReturn(List.of(first, second, other));

        var call = service.publish(7, 10, preview, 41);
        assertEquals("41", call.plateNumber());
        assertEquals("42", call.nextPlateNumber());
        assertEquals(call, service.current(10));
        assertThrows(ResponseStatusException.class, () -> service.publish(7, 10, preview, 43));
        service.clear(7, 10);
        assertEquals("NOT_CURRENTLY_CALLED", service.current(10).phase());
        verify(vehicles, never()).save(any());
    }

    private ReservationVehicle vehicle(long id, long stop) {
        var booking = mock(Reservation.class);
        when(booking.getBoardingStopId()).thenReturn(stop);
        var vehicle = mock(ReservationVehicle.class);
        when(vehicle.getId()).thenReturn(id);
        when(vehicle.getPlateNumber()).thenReturn(String.valueOf(id));
        when(vehicle.getReservationIdReference()).thenReturn(booking);
        return vehicle;
    }
}
