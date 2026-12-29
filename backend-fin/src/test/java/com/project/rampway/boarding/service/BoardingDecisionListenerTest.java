package com.project.rampway.boarding.service;

import com.project.rampway.boarding.dto.BoardingCallDto.*;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.plates.entity.PlateLog;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.ObjectMapper;

class BoardingDecisionListenerTest {
    private final BoardingCallService calls = mock(BoardingCallService.class);
    private final PlateLogRepository plates = mock(PlateLogRepository.class);
    private final VehicleOperationService operations = mock(VehicleOperationService.class);
    private final PlacementService placement = mock(PlacementService.class);
    private final BoardingDecisionListener decisions = new BoardingDecisionListener(calls, plates, operations, placement);
    private final Instant calledAt = Instant.EPOCH.plusSeconds(30);

    @BeforeEach
    void pendingCall() {
        var call = new Call(
                41, 1, "12가-3456", calledAt, BoardingCallPhase.NO_SHOW_ALERTED, null);
        when(calls.claimDecision(8, 10, 41)).thenReturn(new Decision(call, 99, 7));
    }

    @Test
    void boardedRequiresAMatchingRecognitionAfterTheCall() {
        var log = mock(PlateLog.class);
        when(log.getRecognitionType()).thenReturn("LOADING");
        when(log.getStatus()).thenReturn("SUCCESS");
        when(log.getReservationVehicleId()).thenReturn(41L);
        when(log.getRecognizedAt()).thenReturn(calledAt.plusSeconds(1));
        when(log.getPlateNumber()).thenReturn("12가 3456");
        when(plates.findBoardingRecognitions(10L, 41L, calledAt, "12가3456", PageRequest.of(0, 20)))
                .thenReturn(List.of(log));

        assertEquals("BOARDED", decisions.decide(8, 10, 41, false).status());
        verify(operations).complete(VehicleOperation.LOAD, 8, 41, 10, "field-boarding-10-41");
        verify(calls).finishDecision(10, null);
        verifyNoInteractions(placement);
    }

    @Test
    void fieldConfirmationAfterRemindersCanCompleteWithoutCamera() {
        assertEquals("BOARDED", decisions.decide(8, 10, 41, false).status());
        verify(operations).complete(VehicleOperation.LOAD, 8, 41, 10, "field-boarding-10-41");
        verifyNoInteractions(placement);
        verify(calls).finishDecision(10, null);
    }

    @Test
    void thirdAnnouncementAllowsFieldConfirmation() {
        var call = new Call(41, 1, "12가-3456", calledAt, BoardingCallPhase.REMINDER_2, null);
        when(calls.claimDecision(8, 10, 41)).thenReturn(new Decision(call, 99, 7));
        assertEquals("BOARDED", decisions.decide(8, 10, 41, false).status());
        verify(operations).complete(VehicleOperation.LOAD, 8, 41, 10, "field-boarding-10-41");
    }

    @Test
    void noShowRecordsTheFieldDecisionAndWaitsForApprovalOfARearrangement() {
        var result = new ObjectMapper().createObjectNode();
        result.putObject("job").put("id", 100L);
        when(placement.recommend(7, 10, PlacementService.Mode.REARRANGEMENT)).thenReturn(result);

        assertEquals(new Result("REPLAN_DRAFT", 100L),
                decisions.decide(8, 10, 41, true));
        var order = org.mockito.Mockito.inOrder(operations, placement);
        order.verify(operations).fieldNoShow(8, 41, 10, "field-boarding-10-41");
        order.verify(placement).recommend(7, 10, PlacementService.Mode.REARRANGEMENT);
        verify(calls).finishDecision(10, 99L);
    }
}
