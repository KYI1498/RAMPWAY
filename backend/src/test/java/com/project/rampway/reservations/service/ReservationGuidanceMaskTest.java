package com.project.rampway.reservations.service;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ReservationGuidanceMaskTest {
    @Test
    void masksAllButLastFourCharacters() {
        assertEquals("***3456", ReservationGuidanceService.maskPlate("12가3456"));
        assertEquals("****3456", ReservationGuidanceService.maskPlate("123가3456"));
        assertEquals("****", ReservationGuidanceService.maskPlate(null));
        assertEquals("****", ReservationGuidanceService.maskPlate("1234"));
    }
}
