package com.project.rampway.voyages.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.repository.VoyageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DemoVoyageResetServiceTest {
    private final VoyageRepository voyages = mock(VoyageRepository.class);
    private final AdminScopeService scopes = mock(AdminScopeService.class);
    private final JdbcTemplate db = mock(JdbcTemplate.class);

    @Test
    void completedAllowlistedVoyageCanBeResetFromTheUi() {
        var voyage = new Voyage();
        voyage.setVoyageNumber("DEMO-1");
        voyage.setVesselId(8L);
        voyage.setStatus("COMPLETED");
        when(voyages.findById(1L)).thenReturn(Optional.of(voyage));
        var service = new DemoVoyageResetService(voyages, scopes, db, "DEMO-1");
        assertTrue(service.available(4, 1));
        verify(scopes).requireVessel(4, 8, false);
    }

    @Test
    void unlistedVoyageAndMissingConfirmationNeverWrite() {
        var voyage = new Voyage();
        voyage.setVoyageNumber("REAL-1");
        voyage.setVesselId(8L);
        voyage.setStatus("COMPLETED");
        when(voyages.findByIdForUpdate(1L)).thenReturn(Optional.of(voyage));
        var service = new DemoVoyageResetService(voyages, scopes, db, "DEMO-1");
        assertThrows(AdminRequestException.class, () -> service.reset(4, 1, "RESET_DEMO"));
        verifyNoInteractions(db);
        voyage.setVoyageNumber("DEMO-1");
        assertThrows(AdminRequestException.class, () -> service.reset(4, 1, ""));
        verifyNoInteractions(db);
    }

    @Test
    void historyResetRequiresConfirmationAndAnAllowedVoyage() {
        var voyage = new Voyage();
        voyage.setVoyageNumber("REAL-1");
        voyage.setVesselId(8L);
        voyage.setStatus("COMPLETED");
        when(voyages.findByIdForUpdate(1L)).thenReturn(Optional.of(voyage));
        var service = new DemoVoyageResetService(voyages, scopes, db, "DEMO-1");
        assertThrows(AdminRequestException.class, () -> service.resetHistory(4, 1, 2, "ENTRY", ""));
        assertThrows(AdminRequestException.class, () -> service.resetHistory(4, 1, 2, "ENTRY", "RESET_DEMO_HISTORY"));
        verifyNoInteractions(db);
    }
}
