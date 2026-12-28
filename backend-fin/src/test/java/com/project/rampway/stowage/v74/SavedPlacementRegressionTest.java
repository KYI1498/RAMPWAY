package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SavedPlacementRegressionTest {
    @Test void rejectsBlockedVirtualEntryWithoutExportingAProof() {
        var vehicles = new ArrayList<StowageEngine.Vehicle>();
        vehicles.add(new StowageEngine.Vehicle(1, VehicleType.MEDIUM, PriorityType.GENERAL, 4000, 10000, 2000, 2000, 0, 1));
        vehicles.add(new StowageEngine.Vehicle(2, VehicleType.MEDIUM, PriorityType.GENERAL, 4000, 1800, 2000, 2000, 0, 1));
        var rows = new ObjectMapper().createArrayNode();
        rows.addObject().put("reservationVehicleId", 1).put("vesselDeckId", 1)
                .put("xMm", 6400).put("yMm", 12000).put("rotationDeg", 0).put("loadingOrder", 1);
        rows.addObject().put("reservationVehicleId", 2).put("vesselDeckId", 1)
                .put("xMm", 6400).put("yMm", 22000).put("rotationDeg", 0).put("loadingOrder", 2);
        var trace = new ArrayList<FreeSpaceAccess.Proof>();
        assertEquals("BOARDING_PATH_UNVERIFIED:2", ManualPlacementValidation.validate(1, 175277, vehicles, rows, trace));
    }

    @Test void validatesStoredCoordinatesIncludingHalfMillimeters() throws Exception {
        double[][] data = {
            {1,9495,43295,12610,2490,2870,20000},
            {2,6400,33997.5,5135,1740,1970,2300},
            {3,9495,33570,5460,1900,1495,2050},
            {4,3305,33570,5135,1740,1970,2300},
            {5,6400,28100,5460,1900,1495,2050},
            {6,9495,27510,5460,1900,1495,2050},
            {7,3305,24480,5460,1900,1495,2050},
            {8,6400,21450,5460,1900,1495,2050},
            {9,9495,21450,5460,1900,1495,2050},
            {10,3305,14835,12630,2495,2980,25000}
        };
        var vehicles = new ArrayList<StowageEngine.Vehicle>();
        var rows = new ObjectMapper().createArrayNode();
        for (var d : data) {
            vehicles.add(new StowageEngine.Vehicle((long)d[0], d[0] == 1 ? VehicleType.TRUCK_18T : d[0] == 10 ? VehicleType.TRUCK_25T : VehicleType.MEDIUM, PriorityType.GENERAL,
                    (int)d[3],(int)d[4],(int)d[5],d[6],0,1));
            rows.addObject().put("reservationVehicleId",(long)d[0]).put("vesselDeckId",1)
                    .put("xMm",d[1]).put("yMm",d[2]).put("rotationDeg",0).put("loadingOrder",(int)d[0]);
        }
        assertNull(ManualPlacementValidation.validate(1,175277,vehicles,rows));
        ((tools.jackson.databind.node.ObjectNode) rows.get(1)).put("yMm", 28100);
        assertEquals("VEHICLE_CLEARANCE", ManualPlacementValidation.validate(1,175277,vehicles,rows));
    }

    @Test void validatesSavedPlanRatherThanSearchingForAnother() throws Exception {
        var json = new ObjectMapper();
        var input = (tools.jackson.databind.node.ObjectNode) json.readTree("""
                {"executionMode":"VIRTUAL","currentStopOrder":1,
                 "route":[{"id":1,"stopOrder":1},{"id":2,"stopOrder":2}],
                 "decks":[{"id":1,"lengthMm":50200,"widthMm":12800,"maxWeightKg":175277,
                   "layoutData":{"v74":{"profileId":"STERN_40","coordinateContract":"X_FROM_PORT_6400_Y_FROM_BOW","vehicleTypes":{"1":"MEDIUM"}}}}],
                 "vehicles":[{"id":1}],
                 "fullManifest":[{"id":1,"vehicleModelId":1,"boardingStopOrder":1,"alightingStopOrder":2,
                    "allocatedSpacePool":"GENERAL","lengthMm":4000,"widthMm":1800,"heightMm":2000,"weightKg":2000}],
                 "plan":{"placements":[{"reservationVehicleId":1,"vesselDeckId":1,"xMm":6400,"yMm":16000,"rotationDeg":0,"loadingOrder":1}]}}
                """);
        ((tools.jackson.databind.node.ObjectNode) input.path("decks").get(0).path("layoutData").path("v74"))
                .put("geometryFingerprint", HeightZoneProfile.STERN_40.geometryFingerprint);
        var engine = new StowageEngineService(json);
        var initial = engine.request("validate", input);
        assertEquals(true, initial.path("valid").asBoolean(),
                "Saved deck geometry is still validated independently of physical-ramp certification");
        assertEquals(false, initial.path("safe").asBoolean(),
                "Virtual full-width gate cannot be reported as physical route safety");
        assertEquals("UNVERIFIED", initial.path("physicalRampStatus").asString());
        assertEquals("VERIFIED", initial.path("virtualPathStatus").asString());
        assertEquals("VERIFIED", initial.path("routeProof").path("virtualPathStatus").asString());
        assertEquals(true, initial.path("routeProof").path("virtualPlaybackEligible").asBoolean());
        assertEquals(2, initial.path("routeProof").path("events").size());
        assertEquals("PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE", initial.path("physicalValidationReason").asString());
        ((tools.jackson.databind.node.ObjectNode) input.path("plan").path("placements").get(0)).put("xMm",100);
        var result = engine.request("validate", input);
        assertEquals(false, result.path("valid").asBoolean());
        assertEquals("BOUNDARY_HEIGHT_OR_CASING", result.path("reason").asString());
        assertEquals("UNVERIFIED", result.path("virtualPathStatus").asString());
        assertEquals(0, result.path("routeProof").path("events").size());
    }
}
