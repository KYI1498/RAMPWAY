package com.project.rampway.stowage.v74;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
class RegisteredRampGeometryTest {
    final ObjectMapper json=new ObjectMapper();
    @Test void registeredCoordinatesSurviveNormalizationWithoutPhysicalCertification() {
        var layout=(tools.jackson.databind.node.ObjectNode)json.readTree("""
            {"boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
             "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
            """);
        var g=RegisteredRampGeometry.read(layout);
        assertNotNull(g);assertEquals(-2900,g.minX());assertEquals(2900,g.maxX());assertEquals(4600,g.length());
        var normalized=layout.deepCopy();
        normalized.set("boundary",json.readTree("[[0,0],[12800,0],[12800,50200],[0,50200]]"));
        normalized.set("ramps",RegisteredRampGeometry.centeredToEngine(layout,json));
        assertEquals(6400,normalized.path("ramps").get(0).path("x_center_mm").asInt());
        assertEquals(g,RegisteredRampGeometry.read(normalized));
        assertEquals(0,layout.path("ramps").get(0).path("x_center_mm").asInt());
        assertFalse(normalized.path("ramps").get(0).path("physical_verified").asBoolean(false));
    }
    @Test void missingInvalidOrOutOfDeckGeometryCannotBeUsedForTransit() {
        for(String ramp:new String[]{
                "{\"id\":\"BOW_RAMP\",\"x_center_mm\":0,\"z_mm\":0}",
                "{\"id\":\"BOW_RAMP\",\"x_center_mm\":6000,\"z_mm\":0,\"width_mm\":5800,\"length_mm\":4600}",
                "{\"id\":\"BOW_RAMP\",\"x_center_mm\":0,\"z_mm\":1,\"width_mm\":5800,\"length_mm\":4600}"}) {
            var layout=json.readTree("{\"boundary\":[[-6400,0]],\"ramps\":["+ramp+"]}");
            assertNull(RegisteredRampGeometry.read(layout));
        }
    }
    @Test void registeredRampIsPassedToStraightAndCurvedSearch() {
        var layout=json.readTree("""
            {"boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],
             "ramps":[{"id":"BOW_RAMP","x_center_mm":0,"z_mm":0,"width_mm":5800,"length_mm":4600}]}
            """);
        var g=RegisteredRampGeometry.read(layout);
        var v=new StowageEngine.Vehicle(1867,VehicleType.BUS,PriorityType.GENERAL,11395,2500,3780,11000,0,1);
        var car=new ZonePlan.Car(v,3250,12297.5,-1,java.util.List.of());
        var curve=RampCurveTransit.search(car,java.util.List.of(),g.minX(),g.maxX(),g.length());
        assertNotNull(curve);
        assertNull(RampCurveTransit.validate(curve,car,java.util.List.of(),g.minX(),g.maxX(),g.length()));
        var shortCar=new ZonePlan.Car(new StowageEngine.Vehicle(1,VehicleType.SMALL,PriorityType.GENERAL,
                3595,1595,1485,1095,0,1),0,12000,-1,java.util.List.of());
        assertNotNull(TransitRouteSearch.search(0,0,true,shortCar,java.util.List.of(),g.minX(),g.maxX(),g.length()).proof());
    }
}
