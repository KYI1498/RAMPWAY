package com.project.rampway.placement.admin.controller;

import org.junit.jupiter.api.Test;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.service.OperationalVoyageGuard;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.security.AdminRole;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import org.springframework.context.ApplicationEventPublisher;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class RampOperationControllerTest {
    @Test void openingUsesRegisteredGeometryWithoutVoyageClassification() {
        var stops = mock(VoyageStopRepository.class);
        var plans = mock(PlacementPlanRepository.class);
        var scope = mock(AdminScopeService.class);
        var placement = mock(PlacementService.class);
        var controller = new RampOperationController(stops, plans, scope,
                mock(ReservationRepository.class), mock(ReservationVehicleRepository.class),
                mock(ApplicationEventPublisher.class), mock(OperationalVoyageGuard.class), placement);
        var stop = mock(VoyageStop.class);
        when(stop.getStatus()).thenReturn("BOARDING");
        when(stop.getActualArrivalAt()).thenReturn(java.time.Instant.now());
        when(stop.getRampState()).thenReturn("OPEN");
        when(stops.findByIdForUpdate(311L)).thenReturn(java.util.Optional.of(stop));
        when(scope.role(1L)).thenReturn(AdminRole.VESSEL_MANAGER);
        var plan = mock(PlacementPlan.class);
        when(plan.getVoyageStopId()).thenReturn(311L);
        when(plan.getId()).thenReturn(1L);
        when(plan.getRevision()).thenReturn(1);
        when(plan.getStatus()).thenReturn("APPROVED");
        when(plan.getExecutionMode()).thenReturn("FINAL");
        when(plans.findByVoyageStopId(311L)).thenReturn(java.util.List.of(plan));
        var result = controller.change(311L, "open", () -> "1");
        verify(placement).verifyForRampOpen(1L, 1L, plan.getRevision());
        assertEquals("UNVERIFIED", result.get("physicalRampStatus"));
    }
}
