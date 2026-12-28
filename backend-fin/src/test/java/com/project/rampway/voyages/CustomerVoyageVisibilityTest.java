package com.project.rampway.voyages;

import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.service.CustomerVoyageVisibility;
import com.project.rampway.voyages.service.DemoVoyageGuard;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

// 고객 공개와 시연 표식은 실행 프로파일에 의존하지 않는다.
class CustomerVoyageVisibilityTest {
    @Test void hidesDemoAndRequiresBothMarkers() {
        var voyage = new Voyage();
        voyage.setVoyageNumber("에스트래픽호-20261230-0750");
        voyage.setStatusReason("STERN_40_DEMO");
        voyage.setVesselId(3L);
        assertTrue(new CustomerVoyageVisibility().isHidden(voyage));
        assertTrue(DemoVoyageGuard.isDemoVoyage(voyage));
        voyage.setVesselId(1L);
        assertFalse(DemoVoyageGuard.isDemoVoyage(voyage));
        assertTrue(DemoVoyageGuard.hasDemoMarker(voyage));
        voyage.setVoyageNumber("REAL-VOYAGE");
        voyage.setStatusReason(null);
        assertFalse(DemoVoyageGuard.hasDemoMarker(voyage));
    }
}
