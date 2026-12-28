package com.project.rampway.voyages;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.service.DemoVoyageGuard;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 시연 요청과 운영 요청이 서로의 항차를 대상으로 실행되지 않는지 확인한다.
class DemoVoyageGuardTest {
    @Test
    void legacyDemoRequiresExactMarkerPairAndVessel() {
        var voyage = new Voyage();
        voyage.setVesselId(3L);
        voyage.setVoyageNumber("RW-DEMO24-20261230-0750");
        voyage.setStatusReason("RW-DEMO24-20261230");
        assertTrue(DemoVoyageGuard.isDemoVoyage(voyage));
        assertTrue(DemoVoyageGuard.hasDemoMarker(voyage));
        voyage.setVesselId(1L);
        assertFalse(DemoVoyageGuard.isDemoVoyage(voyage));
        voyage.setVesselId(3L);
        voyage.setStatusReason("OTHER");
        assertFalse(DemoVoyageGuard.isDemoVoyage(voyage));
    }

    @Test void rejectsCrossModeAndProtectsOperationalVessel() {
        var voyages = mock(VoyageRepository.class);
        var stops = mock(VoyageStopRepository.class);
        var guard = new DemoVoyageGuard(voyages, stops);
        var demo = new Voyage();
        demo.setId(261L);
        demo.setVesselId(3L);
        demo.setStatusReason("STERN_40_DEMO");
        var real = new Voyage();
        real.setId(10L);
        real.setVesselId(1L);
        var demoStop = new VoyageStop();
        demoStop.setVoyageId(261L);
        var realStop = new VoyageStop();
        realStop.setVoyageId(10L);
        when(stops.findById(1281L)).thenReturn(Optional.of(demoStop));
        when(stops.findById(20L)).thenReturn(Optional.of(realStop));
        when(voyages.findById(261L)).thenReturn(Optional.of(demo));
        when(voyages.findById(10L)).thenReturn(Optional.of(real));
        assertDoesNotThrow(() -> guard.requireDemoStop(9, 1281));
        assertDoesNotThrow(() -> guard.requireOperationalStop(9, 20));
        assertThrows(AdminRequestException.class, () -> guard.requireDemoStop(9, 20));
        assertThrows(AdminRequestException.class, () -> guard.requireOperational(9, 261L));
        real.setStatusReason("STERN_40_DEMO");
        assertFalse(DemoVoyageGuard.isDemoVoyage(real));
        assertThrows(AdminRequestException.class, () -> guard.requireDemoStop(9, 20));
    }
}
