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

// 담당 권한과 요청 동작을 확인하고 잘못된 요청의 저장을 차단한다.
class RampOperationControllerTest {
    private final VoyageStopRepository stops = mock(VoyageStopRepository.class);
    private final AdminScopeService scope = mock(AdminScopeService.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final RampOperationController controller = new RampOperationController(stops,
            mock(PlacementPlanRepository.class), scope, mock(ReservationRepository.class),
            mock(ReservationVehicleRepository.class), events,
            mock(com.project.rampway.voyages.service.OperationalVoyageGuard.class),
            mock(com.project.rampway.placement.admin.service.PlacementService.class));

    @Test
    void rejectsUnassignedManager() {
        when(scope.role(5)).thenReturn(AdminRole.FIELD_MANAGER);
        assertThrows(RuntimeException.class, () -> controller.change(10, "open", () -> "5"));
        verifyNoInteractions(stops, events);
    }

    @Test
    void rejectsInvalidRampActionWithoutPersisting() {
        when(scope.role(5)).thenReturn(AdminRole.VESSEL_MANAGER);
        assertThrows(RuntimeException.class, () -> controller.change(10, "invalid", () -> "5"));
        verify(stops, never()).save(any());
        verifyNoInteractions(events);
    }
}
