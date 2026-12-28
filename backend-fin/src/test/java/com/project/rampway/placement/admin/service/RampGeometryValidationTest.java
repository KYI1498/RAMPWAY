package com.project.rampway.placement.admin.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class RampGeometryValidationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final String input = """
            {"decks":[{"layoutData":{"boundary":[[0,0]],"ramps":[
              {"x_center_mm":6400,"z_mm":0,"width_mm":4600,"length_mm":6000,
               "slope_deg":8,"max_load_kg":40000}
            ]}}],"vehicles":[{"id":1,"widthMm":1800,"lengthMm":4000,"actualWeightKg":2000}]}
            """;
    private final String proof = """
            {"routeProof":{"events":[{"reservationVehicleId":1,
              "waypoints":[{"xMm":6400,"yMm":-2000},{"xMm":6400,"yMm":2000}]}]}}
            """;

    @Test void acceptsRegisteredGeometryAndRejectsMissingOrNarrowRamps() {
        assertNull(RampGeometryValidation.failure(json.readTree(input), json.readTree(proof)));
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.failure(
                json.readTree(input.replace("\"width_mm\":4600,", "")), json.readTree(proof)));
        assertEquals("RAMP_VEHICLE_LIMIT_EXCEEDED", RampGeometryValidation.failure(
                json.readTree(input.replace("4600", "1500")), json.readTree(proof)));
    }

    @Test void rejectsPathOutsideRamp() {
        assertEquals("RAMP_GATE_PATH_OUTSIDE", RampGeometryValidation.failure(
                json.readTree(input), json.readTree(proof.replace("6400", "1000"))));
    }

    @Test void explainsDemoAssumptionsWithoutTreatingThemAsPhysicalGeometry() {
        var assumed = json.readTree("""
                {"decks":[{"layoutData":{"demo_ramp_assumption":{"width_mm":4600,
                  "length_mm":5800,"physical_verified":false,"source":"DEMO_ASSUMPTION"}}}]}
                """);
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.failure(assumed, json.readTree(proof)));
        assertTrue(RampGeometryValidation.geometryHelp(assumed).contains("시연 가정값"));
    }

    @Test void demoDimensionsAreCheckedWithoutClaimingPhysicalVerification() {
        var assumed = json.readTree("""
                {"decks":[{"layoutData":{"demo_ramp_assumption":{"width_mm":4600,"length_mm":5800}}}],
                 "vehicles":[{"id":1,"widthMm":1800,"lengthMm":4000}]}
                """);
        var route = json.readTree("""
                {"routeProof":{"events":[{"reservationVehicleId":1,"verified":true}]}}
                """);
        assertNull(RampGeometryValidation.demoFailure(assumed, route, false));
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.failure(assumed, route));
        assertEquals("RAMP_VEHICLE_LIMIT_EXCEEDED", RampGeometryValidation.demoFailure(
                json.readTree(assumed.toString().replace("1800", "5000")), route, false));
        assertNull(RampGeometryValidation.demoFailure(
                json.readTree(assumed.toString().replace("4000", "11395")), route, false));
        var seedWithoutAssumption = json.readTree("""
                {"decks":[{"layoutData":{}}],"vehicles":[{"id":1,"widthMm":2500,"lengthMm":11395}]}
                """);
        assertEquals("RAMP_GEOMETRY_REQUIRED", RampGeometryValidation.demoFailure(seedWithoutAssumption, route, false));
        assertNull(RampGeometryValidation.demoFailure(seedWithoutAssumption, route, true));
    }
}
