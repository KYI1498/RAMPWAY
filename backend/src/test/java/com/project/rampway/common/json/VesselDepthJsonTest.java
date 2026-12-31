package com.project.rampway.common.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import org.junit.jupiter.api.Test;
import com.project.rampway.vessels.entity.Vessel;
import tools.jackson.databind.ObjectMapper;

class VesselDepthJsonTest {
    @Test void vesselDepthIsDistinctFromDeckVehicleHeight() {
        var vessel = new Vessel();
        vessel.updateDepthMm(3000);
        var result = new JpaJson(new ObjectMapper()).view(vessel);
        assertEquals(3000, result.path("depthMm").asInt());
    }
}
