package com.project.rampway.placement.admin.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RampOpeningPathValidationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final String input = """
        {"decks":[{"layoutData":{"profile":"STERN_40",
          "boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
          "parking_boundary":[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
          "clearance":{"vehicle_mm":600,"wall_mm":600},
          "obstacles":[{"type":"CASING","x_min_mm":-800,"x_max_mm":800,"z_min_mm":42900,"z_max_mm":49900,
             "exclusion_zone":{"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}],
          "height_zones":[{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
            {"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}],
          "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}}],
         "vehicles":[{"id":1011,"lengthMm":3595,"widthMm":1595,"heightMm":1485,"actualWeightKg":1300}]}
        """;
    private final String result = """
        {"routeProof":{"events":[
          {"reservationVehicleId":1011,"action":"BOARD","stopOrder":1,"eventSequence":1,"verified":true,
           "xMm":3737.5,"yMm":37292.5,"lengthMm":3595,"widthMm":1595,"heightMm":1485,
           "waypoints":[{"xMm":3737.5,"yMm":-1797.5},{"xMm":3737.5,"yMm":1797.5},{"xMm":3737.5,"yMm":37292.5}]},
          {"reservationVehicleId":1011,"action":"UNLOAD","stopOrder":2,"eventSequence":2,"verified":true,
           "xMm":3737.5,"yMm":37292.5,"lengthMm":3595,"widthMm":1595,"heightMm":1485}]}}
        """;
    @Test void replanBothDirectionsFromRegisteredRamp() {
        var in=json.readTree(input); var proof=json.readTree(result);
        assertEquals("RAMP_GATE_PATH_OUTSIDE",RampGeometryValidation.routeFailure(in,proof));
        assertNull(RampOpeningPathValidation.validate(in,proof).failure());
    }
    @Test void rejectChangedPoseOrMissingRamp() {
        assertNotNull(RampOpeningPathValidation.validate(json.readTree(input),
            json.readTree(result.replaceFirst("37292.5", "49900"))).failure());
        assertNotNull(RampOpeningPathValidation.validate(json.readTree(input.replace("5800,\"length_mm", "0,\"length_mm")),
            json.readTree(result)).failure());
    }
}
