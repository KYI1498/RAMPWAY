package com.project.rampway.placement.admin.controller;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RampOperationControllerTest {
    @Test
    void onlyExplicitDemoVoyagesUseVirtualRamp() {
        assertTrue(RampOperationController.isDemoVoyage("STERN_40_DEMO", "example"));
        assertTrue(RampOperationController.isDemoVoyage(null, "RW-DEMO24-20261230"));
        assertFalse(RampOperationController.isDemoVoyage(null, "RW-DEC26-20261228-S3"));
        assertFalse(RampOperationController.isDemoVoyage(null, null));
    }
}
