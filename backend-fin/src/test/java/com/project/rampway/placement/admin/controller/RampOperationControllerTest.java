package com.project.rampway.placement.admin.controller;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.AdminRole;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 시연 제어가 운영 데이터를 저장하거나 운항 이벤트를 발행하지 않는지 확인한다.
class RampOperationControllerTest {
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final AdminScopeService scope = mock(AdminScopeService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final RampOperationController controller = new RampOperationController(stops,
            mock(PlacementPlanRepository.class), scope, mock(ReservationRepository.class),
            mock(ReservationVehicleRepository.class), events,
            mock(com.project.rampway.voyages.service.DemoVoyageGuard.class));

    @Test
    void rejectsUnassignedManager() {
        when(scope.role(5)).thenReturn(AdminRole.FIELD_MANAGER);
        assertThrows(RuntimeException.class, () -> controller.demoChange(10, "open", () -> "5"));
        verifyNoInteractions(stops, events);
    }

    @Test
    void demoReturnsSimulationWithoutPersisting() {
        when(scope.role(5)).thenReturn(AdminRole.VESSEL_MANAGER);
        var stop = new VoyageStop();
        stop.setVoyageId(20L);
        when(stops.findById(10L)).thenReturn(Optional.of(stop));
        var result = controller.demoChange(10, "open", () -> "5");
        assertEquals("OPEN", result.get("rampState"));
        assertEquals(true, result.get("simulation"));
        verify(stops, never()).save(any());
        verifyNoInteractions(events);
    }
}
