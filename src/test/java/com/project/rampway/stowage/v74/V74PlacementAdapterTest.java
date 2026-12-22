package com.project.rampway.stowage.v74;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.project.rampway.common.exception.AdminRequestException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class V74PlacementAdapterTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void replanKeepsLoadedCoordinatesExcludesNoShowAndValidatesRemainingVoyage() throws Exception {
        var engine = new StowageEngineService(json);
        var input = (tools.jackson.databind.node.ObjectNode) fixture();
        input.put("executionMode","REARRANGEMENT").put("currentStopOrder",1);
        input.set("route",json.readTree("[{\"id\":1,\"stopOrder\":1},{\"id\":2,\"stopOrder\":2},{\"id\":3,\"stopOrder\":3}]"));
        input.set("fullManifest",json.readTree("""
            [{"id":1,"vehicleModelId":1,"allocatedSpacePool":"GENERAL","lengthMm":5460,"widthMm":1900,"heightMm":1495,
              "weightKg":2000,"actualWeightKg":2000,"boardingStopOrder":1,"alightingStopOrder":3,"status":"LOADED",
              "actualPosition":{"deckId":3,"xMm":3310,"yMm":18000,"rotationDeg":0}},
             {"id":2,"vehicleModelId":1,"allocatedSpacePool":"GENERAL","lengthMm":5460,"widthMm":1900,"heightMm":1495,
              "weightKg":2000,"actualWeightKg":2000,"boardingStopOrder":1,"alightingStopOrder":2,"status":"NO_SHOW"},
             {"id":3,"vehicleModelId":1,"allocatedSpacePool":"GENERAL","lengthMm":5460,"widthMm":1900,"heightMm":1495,
              "weightKg":2000,"actualWeightKg":2000,"boardingStopOrder":1,"alightingStopOrder":2,"status":"CHECKED_IN"}]
            """));
        var placements=engine.request("recommend",input).path("candidates").get(0).path("placements");
        org.junit.jupiter.api.Assertions.assertEquals(2,placements.size());
        var fixed=placements.get(0);
        org.junit.jupiter.api.Assertions.assertEquals(1,fixed.path("reservationVehicleId").asLong());
        org.junit.jupiter.api.Assertions.assertTrue(fixed.path("isFixed").asBoolean());
        org.junit.jupiter.api.Assertions.assertEquals(3310,fixed.path("xMm").asInt());
        org.junit.jupiter.api.Assertions.assertEquals(18000,fixed.path("yMm").asInt());
        input.putObject("plan").set("placements",placements);
        org.junit.jupiter.api.Assertions.assertTrue(engine.request("validate",input).path("valid").asBoolean());
        ((tools.jackson.databind.node.ObjectNode)fixed).put("xMm",3400);
        assertThrows(AdminRequestException.class,()->engine.request("validate",input));
        input.put("currentStopOrder",2);
        input.set("fullManifest",json.readTree("""
            [{"id":1,"vehicleModelId":1,"allocatedSpacePool":"GENERAL","lengthMm":5460,"widthMm":1900,"heightMm":1495,
              "weightKg":2000,"actualWeightKg":2000,"boardingStopOrder":1,"alightingStopOrder":3,"status":"LOADED",
              "actualPosition":{"deckId":3,"xMm":3310,"yMm":18000,"rotationDeg":0}}]
            """));
        org.junit.jupiter.api.Assertions.assertEquals(1,engine.request("recommend",input).path("candidates").get(0).path("placements").size());
    }

    @Test
    void acceptsTheCompleteSyntheticStern40GeometryContract() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        assertDoesNotThrow(() -> adapter.verify(fixture()));
    }

    @Test
    void rejectsAChangedAxisEvenWhenTheFingerprintMatches() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        JsonNode input = fixture();
        ((tools.jackson.databind.node.ObjectNode) input.path("decks").get(0)
                .path("layoutData").path("coordinate_system")).put("z_axis", "TRANSVERSE");
        assertThrows(AdminRequestException.class, () -> adapter.verify(input));
    }

    @Test
    void rejectsAChangedCasingClearanceEvenWhenTheFingerprintMatches() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        JsonNode input = fixture();
        ((tools.jackson.databind.node.ObjectNode) input.path("decks").get(0)
                .path("layoutData").path("obstacles").get(0)
                .path("exclusion_zone")).put("z_min_mm", 41_899);
        assertThrows(AdminRequestException.class, () -> adapter.verify(input));
    }

    @Test
    void acceptsSignedVirtualDeckAndRejectsChangedGeometry() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var input = (tools.jackson.databind.node.ObjectNode) fixture();
        var vessel = (tools.jackson.databind.node.ObjectNode) input.path("vessel");
        vessel.putNull("description");
        vessel.put("maxTotalLoadKg", 177277);
        var deck = (tools.jackson.databind.node.ObjectNode) input.path("decks").get(0);
        var layout = (tools.jackson.databind.node.ObjectNode) deck.path("layoutData");
        ((tools.jackson.databind.node.ObjectNode) layout.path("v74")).put("sourceContract", "RAMPWAY_SIGNED_VIRTUAL_V1");
        layout.put("virtual_deck", true);
        layout.putObject("weight_budget").put("vehicle_limit_kg", 175277);
        layout.set("boundary", json.readTree("[[-6400,0],[6400,0],[6400,50200],[-6400,50200]]"));
        layout.set("parking_boundary", json.readTree("[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]]"));
        layout.set("height_zones", json.readTree("""
                [{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":32400,"max_height_mm":4500},
                 {"id":"STERN_RESTRICTED","z_min_mm":32400,"z_max_mm":49600,"max_height_mm":3000}]
                """));
        layout.set("obstacles", json.readTree("""
                [{"id":"CENTER_CASING","type":"CASING","x_min_mm":-800,"x_max_mm":800,
                  "z_min_mm":42900,"z_max_mm":49900,"exclusion_zone":
                  {"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}]
                """));
        layout.set("clearance", json.readTree("""
                {"vehicle_mm":600,"wall_mm":600,"front_mm":600,"rear_mm":600,
                 "casing_side_mm":600,"casing_entrance_mm":1000}
                """));
        layout.set("restricted_zones", json.readTree("""
                [{"id":"BOW_MOVEMENT_ZONE","x_min_mm":-6400,"x_max_mm":6400,"z_min_mm":0,"z_max_mm":6000}]
                """));
        layout.putArray("lanes");
        layout.set("ramps", json.readTree("""
                [{"id":"BOW_RAMP","position":"BOW_CENTER","x_center_mm":0,"z_mm":0}]
                """));
        layout.putObject("lane_policy").put("type", "DYNAMIC").put("require_swept_footprint_validation", true);
        deck.set("protectedVehicleZones", json.readTree("{\"WHITELIST\":[],\"ISLAND_RESIDENT\":[]}"));
        input.set("route", json.readTree("[{\"stopOrder\":1},{\"stopOrder\":2}]"));
        try {
            adapter.verify(input);
        } catch (AdminRequestException error) {
            throw new AssertionError(error.code(), error);
        }
        ((tools.jackson.databind.node.ObjectNode) layout.path("obstacles").get(0))
                .put("x_max_mm", 801);
        assertThrows(AdminRequestException.class, () -> adapter.verify(input));
    }

    @Test
    void acceptsCurrentCenteredDynamicDeckAndRejectsShiftedHeight() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        JsonNode input = fixture();
        var vessel = (tools.jackson.databind.node.ObjectNode)input.path("vessel");
        vessel.put("depthMm",3000).put("maxTotalLoadKg",177277);
        var deck = (tools.jackson.databind.node.ObjectNode)input.path("decks").get(0);
        deck.put("usableVehicleAreaMm2",477240000);
        var layout=(tools.jackson.databind.node.ObjectNode)deck.path("layoutData");
        layout.set("boundary",json.readTree("[[-6400,0],[6400,0],[6400,50200],[-6400,50200]]"));
        layout.set("parking_boundary",json.readTree("[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]]"));
        layout.set("height_zones",json.readTree("[{\"id\":\"BOW_OPEN\",\"z_min_mm\":6600,\"z_max_mm\":30120,\"max_height_mm\":4500},{\"id\":\"STERN_RESTRICTED\",\"z_min_mm\":30120,\"z_max_mm\":50200,\"max_height_mm\":3000}]"));
        layout.set("obstacles",json.readTree("[{\"id\":\"CENTER_CASING\",\"x_min_mm\":-800,\"x_max_mm\":800,\"z_min_mm\":42900,\"z_max_mm\":49900,\"exclusion_zone\":{\"x_min_mm\":-1400,\"x_max_mm\":1400,\"z_min_mm\":41900,\"z_max_mm\":50200}}]"));
        layout.set("lanes",json.createArrayNode());
        layout.set("lane_policy",json.readTree("{\"type\":\"DYNAMIC\",\"require_path_validation\":true,\"require_swept_footprint_validation\":true}"));
        layout.set("ramps",json.readTree("[{\"id\":\"BOW_RAMP\",\"z_mm\":0,\"x_center_mm\":0}]"));
        layout.set("areas",json.readTree("{\"usable_parking_area_mm2\":477240000,\"bow_parking_area_mm2\":272832000,\"stern_parking_area_mm2\":204408000}"));
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        ((tools.jackson.databind.node.ObjectNode)layout.path("height_zones").get(1)).put("z_min_mm",30121);
        assertThrows(AdminRequestException.class, () -> adapter.verifyNativeCentered(input));
    }

    private JsonNode fixture() throws Exception {
        String fingerprint = HeightZoneProfile.STERN_40.geometryFingerprint;
        String source = """
                {
                  "executionMode":"FINAL",
                  "vessel":{"lengthMm":56470,"widthMm":13500,"maxTotalLoadKg":175277,"maxVehicleWeightKg":5000,"description":"SYNTHETIC TEST ONLY"},
                  "decks":[{"id":3,"lengthMm":50200,"widthMm":12800,"heightMm":4500,"maxWeightKg":175277,"usableVehicleAreaMm2":324538000,
                    "protectedVehicleZones":{"basis":"V74_CASING_CLEARANCE","zones":[{"id":"CASING_CLEARANCE","x_min_mm":5000,"x_max_mm":7800,"z_min_mm":41900,"z_max_mm":50200}]},
                    "layoutData":{"profile":"STERN_40","unit":"mm","coordinate_system":{"origin":[0,0,0],"x_axis":"TRANSVERSE","y_axis":"HEIGHT","z_axis":"BOW_TO_STERN"},
                      "boundary":[[0,0],[12800,0],[12800,50200],[0,50200]],
                      "height_zones":[{"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}],
                      "obstacles":[{"id":"ENGINE_CASING","type":"CASING","x_min_mm":5600,"x_max_mm":7200,"z_min_mm":42900,"z_max_mm":49900,"exclusion_zone":{"x_min_mm":5000,"x_max_mm":7800,"z_min_mm":41900,"z_max_mm":50200}}],
                      "lanes":[
                        {"center_x_mm":3310,"width_mm":2490,"z_start_mm":6600,"z_end_mm":24000},
                        {"center_x_mm":6400,"width_mm":2490,"z_start_mm":6600,"z_end_mm":24000},
                        {"center_x_mm":9490,"width_mm":2490,"z_start_mm":6600,"z_end_mm":24000},
                        {"center_x_mm":1550,"width_mm":1900,"z_start_mm":24000,"z_end_mm":49600},
                        {"center_x_mm":4050,"width_mm":1900,"z_start_mm":24000,"z_end_mm":49600},
                        {"center_x_mm":8750,"width_mm":1900,"z_start_mm":24000,"z_end_mm":49600},
                        {"center_x_mm":11250,"width_mm":1900,"z_start_mm":24000,"z_end_mm":49600}],
                      "ramps":[],"ramp_visual_status":"VISUAL_ONLY_NO_PHYSICAL_GEOMETRY",
                      "v74":{"profileId":"STERN_40","geometryFingerprint":"%s","coordinateContract":"X_FROM_PORT_6400_Y_FROM_BOW","capRatio":1.0,"vehicleTypes":{"1":"MEDIUM"},"areaBasis":"V74_FIXED_GRID"}}
                  }],"vehicles":[]
                }
                """.formatted(fingerprint);
        return json.readTree(source);
    }
}
