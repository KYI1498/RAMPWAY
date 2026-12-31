package com.project.rampway.voyages;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.service.OperationalVoyageGuard;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OperationalVoyageGuardTest {
    @Test void acceptsExistingVoyagesAndRejectsMissingStops() {
        var voyages = mock(VoyageRepository.class);
        var stops = mock(VoyageStopRepository.class);
        var guard = new OperationalVoyageGuard(voyages, stops);
        var stop = new VoyageStop();
        stop.setVoyageId(261L);
        when(stops.findById(1281L)).thenReturn(Optional.of(stop));
        when(voyages.existsById(261L)).thenReturn(true);
        assertDoesNotThrow(() -> guard.requireOperationalStop(9, 1281));
        assertThrows(AdminRequestException.class, () -> guard.requireOperationalStop(9, 20));
    }
}
