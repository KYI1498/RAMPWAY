package com.project.rampway.boarding.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BoardingCallPhaseTest {
    @Test void recognitionWaitsForParkingConfirmation() {
        for (var phase : new BoardingCallPhase[]{BoardingCallPhase.CALLED, BoardingCallPhase.REMINDER_1,
                BoardingCallPhase.REMINDER_2, BoardingCallPhase.REMINDER_3}) {
            assertEquals(BoardingCallPhase.ENTERED, phase.onRecognition());
            assertEquals(BoardingCallPhase.ENTERED, phase.onRecognition().onTimeout());
        }
    }

    @Test void threeRemindersThenOneTerminalAlert() {
        var phase = BoardingCallPhase.CALLED;
        for (var expected : new BoardingCallPhase[]{BoardingCallPhase.REMINDER_1, BoardingCallPhase.REMINDER_2,
                BoardingCallPhase.REMINDER_3, BoardingCallPhase.NO_SHOW_ALERTED}) {
            phase = phase.onTimeout();
            assertEquals(expected, phase);
        }
        assertEquals(BoardingCallPhase.NO_SHOW_ALERTED, phase.onTimeout());
    }
}
