package com.project.rampway.voyages;

import com.project.rampway.voyages.entity.Voyage;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VoyageBookingPolicyTest {
    @Test void defaultsToPreviousDayInKoreaAndPreservesExplicitDeadline() {
        var voyage = new Voyage();
        voyage.setScheduledDepartureAt(Instant.parse("2026-12-29T22:50:00Z"));
        assertEquals(Instant.parse("2026-12-29T14:59:00Z"), voyage.onlineBookingDeadline());
        var explicit = Instant.parse("2026-12-29T10:00:00Z");
        voyage.setOnlineBookingClosesAt(explicit);
        assertEquals(explicit, voyage.onlineBookingDeadline());
    }

    @Test void hidesDemoFromCustomersWithoutChangingOrdinaryVoyages() {
        var voyage = new Voyage();
        voyage.setVoyageNumber("에스트래픽호-20261230-0750");
        voyage.setStatusReason("STERN_40_DEMO");
        assertTrue(voyage.isCustomerHidden());
        voyage.setStatusReason(null);
        assertTrue(voyage.isCustomerHidden());
        voyage.setVoyageNumber("RW-20261230");
        assertFalse(voyage.isCustomerHidden());
        voyage.setVoyageNumber("TEST-V74-DAILY-001");
        assertTrue(voyage.isCustomerHidden());
    }
}
