package com.project.rampway.stowage.v74;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.project.rampway.common.exception.AdminRequestException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class V74PlacementAdapterTest {
    private final ObjectMapper json = new ObjectMapper();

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
    void addsDemoPassengerTypesToTheExistingV74Contract() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var input = (tools.jackson.databind.node.ObjectNode) fixture();
        ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("vehicleModelId", 5).put("vehicleType", "BUS")
                .put("lengthMm", 11395).put("widthMm", 2500).put("heightMm", 3780);
        ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("vehicleModelId", 1001).put("vehicleType", "PASSENGER_CAR")
                .put("lengthMm", 3595).put("widthMm", 1595).put("heightMm", 1460);
        ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("vehicleModelId", 1002).put("vehicleType", "PASSENGER_CAR")
                .put("lengthMm", 4845).put("widthMm", 1835).put("heightMm", 1455);
        input.set("fullManifest", json.readTree("""
                [{"vehicleModelId":1003,"vehicleType":"PASSENGER_CAR",
                  "lengthMm":3595,"widthMm":1595,"heightMm":1460}]
                """));

        JsonNode mapped = adapter.mapDemoPassengerTypes(input);
        JsonNode types = mapped.path("decks").get(0).path("layoutData").path("v74").path("vehicleTypes");
        assertEquals("BUS", types.path("5").asString());
        assertEquals("SMALL", types.path("1001").asString());
        assertEquals("MEDIUM", types.path("1002").asString());
        assertEquals("SMALL", types.path("1003").asString());
        assertEquals("MEDIUM", types.path("1").asString());
    }

    @Test
    void mapsTheRegisteredTractorModelToTrackOnlyForItsExactDimensions() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var input = (tools.jackson.databind.node.ObjectNode) fixture();
        input.put("executionMode", "VIRTUAL");
        ((tools.jackson.databind.node.ObjectNode) input.path("vessel")).put("maxVehicleWeightKg", 7000);
        var vehicle = ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("id", 12062).put("vehicleModelId", 4).put("vehicleType", "OTHER")
                .put("lengthMm", 4855).put("widthMm", 2310).put("heightMm", 2915)
                .put("weightKg", 6520);
        input.set("fullManifest", json.createArrayNode().add(vehicle.deepCopy()));
        var mapped = adapter.mapDemoPassengerTypes(input);
        assertEquals("TRACK", mapped.path("decks").get(0).path("layoutData")
                .path("v74").path("vehicleTypes").path("4").asString());
        assertDoesNotThrow(() -> adapter.verify(mapped));
        ((tools.jackson.databind.node.ObjectNode) mapped.path("decks").get(0).path("layoutData")
                .path("v74").path("vehicleTypes")).put("4", "SMALL");
        assertEquals("VEHICLE_TYPE_CONTRACT_MISMATCH",
                assertThrows(AdminRequestException.class, () -> adapter.verify(mapped)).code());
        ((tools.jackson.databind.node.ObjectNode) mapped.path("decks").get(0).path("layoutData")
                .path("v74").path("vehicleTypes")).put("4", "TRACK");
        ((tools.jackson.databind.node.ObjectNode) mapped.path("vehicles").get(0)).put("widthMm", 2311);
        assertEquals("VEHICLE_MODEL_DIMENSIONS_MISMATCH",
                assertThrows(AdminRequestException.class, () -> adapter.verify(mapped)).code());
    }

    @Test
    void tractorReachesPlacementSearchAndIndependentSafetyReplay() throws Exception {
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var input = (tools.jackson.databind.node.ObjectNode) fixture();
        input.put("executionMode", "VIRTUAL").put("currentStopOrder", 1);
        ((tools.jackson.databind.node.ObjectNode) input.path("vessel")).put("maxVehicleWeightKg", 7000);
        input.set("route", json.readTree("[{\"id\":6263,\"stopOrder\":1},{\"id\":6264,\"stopOrder\":2}]"));
        var row = ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("id", 12062).put("vehicleModelId", 4).put("vehicleType", "OTHER")
                .put("lengthMm", 4855).put("widthMm", 2310).put("heightMm", 2915)
                .put("weightKg", 6520).put("status", "RESERVED")
                .put("boardingStopOrder", 1).put("alightingStopOrder", 2)
                .put("allocatedSpacePool", "GENERAL");
        input.set("fullManifest", json.createArrayNode().add(row.deepCopy()));

        JsonNode result = adapter.request("recommend", input);
        JsonNode placements = result.path("candidates").get(0).path("placements");
        assertEquals(1, placements.size());
        assertEquals(12062, placements.get(0).path("reservationVehicleId").asLong());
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
        ((tools.jackson.databind.node.ObjectNode) layout.path("v74").path("vehicleTypes")).put("5", "BUS");
        ((tools.jackson.databind.node.ObjectNode) layout.path("v74")).putObject("vehicleDimensions")
                .putObject("5").put("lengthMm", 11395).put("widthMm", 2500).put("heightMm", 3780);
        layout.put("virtual_deck", true);
        layout.putObject("weight_budget").put("vehicle_limit_kg", 175277);
        layout.set("boundary", json.readTree("[[-6400,0],[6400,0],[6400,50200],[-6400,50200]]"));
        layout.set("parking_boundary", json.readTree("[[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]]"));
        layout.set("height_zones", json.readTree("""
                [{"id":"BOW_OPEN","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
                 {"id":"STERN_RESTRICTED","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}]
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
        ((tools.jackson.databind.node.ArrayNode) input.path("vehicles"))
                .addObject().put("vehicleModelId", 5).put("vehicleType", "BUS")
                .put("lengthMm", 11395).put("widthMm", 2500).put("heightMm", 3780)
                .put("weightKg", 3000).put("actualWeightKg", 3000)
                .put("boardingStopOrder", 1).put("alightingStopOrder", 2);
        input.put("currentStopOrder", 1);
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
        layout.set("ramps",json.readTree("[{\"id\":\"BOW_RAMP\",\"z_mm\":0,\"x_center_mm\":0,\"width_mm\":5800,\"length_mm\":4600}]"));
        layout.set("areas",json.readTree("{\"usable_parking_area_mm2\":477240000,\"bow_parking_area_mm2\":272832000,\"stern_parking_area_mm2\":204408000}"));
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        var normalized=(JsonNode)org.springframework.test.util.ReflectionTestUtils.invokeMethod(adapter,"normalizeForEngine",input);
        var engineLayout=normalized.path("decks").get(0).path("layoutData");
        assertEquals(6400,engineLayout.path("ramps").get(0).path("x_center_mm").asInt());
        assertEquals(5800,engineLayout.path("ramps").get(0).path("width_mm").asInt());
        assertEquals(4600,engineLayout.path("ramps").get(0).path("length_mm").asInt());
        assertEquals(0,layout.path("ramps").get(0).path("x_center_mm").asInt());
        assertEquals("GEOMETRY_ONLY_UNVERIFIED",engineLayout.path("ramp_visual_status").asString());
        var vehicles = (tools.jackson.databind.node.ArrayNode) input.path("vehicles");
        vehicles.addObject().put("vehicleModelId", 6).put("vehicleType", "TRUCK").put("lengthMm", 12610).put("widthMm", 2490).put("heightMm", 2870);
        var truck = vehicles.addObject().put("vehicleModelId", 7).put("vehicleType", "TRUCK").put("lengthMm", 12630).put("widthMm", 2495).put("heightMm", 2980);
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        vehicles.addObject().put("vehicleModelId", 1001).put("vehicleType", "PASSENGER_CAR")
                .put("lengthMm", 3595).put("widthMm", 1595).put("heightMm", 1460);
        vehicles.addObject().put("vehicleModelId", 1002).put("vehicleType", "PASSENGER_CAR")
                .put("lengthMm", 4845).put("widthMm", 1835).put("heightMm", 1455);
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        vehicles.remove(vehicles.size() - 1);
        vehicles.remove(vehicles.size() - 1);
        var contract = ((tools.jackson.databind.node.ObjectNode) layout.path("v74"))
                .put("sourceContract", "RAMPWAY_SIGNED_VIRTUAL_V1");
        ((tools.jackson.databind.node.ObjectNode) contract.path("vehicleTypes"))
                .put("14", "SMALL").put("15", "MEDIUM").put("5", "BUS")
                .put("6", "TRUCK_18T").put("7", "TRUCK_25T");
        var dimensions = contract.putObject("vehicleDimensions");
        dimensions.putObject("14").put("lengthMm", 3595).put("widthMm", 1595).put("heightMm", 1460);
        dimensions.putObject("15").put("lengthMm", 4845).put("widthMm", 1835).put("heightMm", 1455);
        dimensions.putObject("5").put("lengthMm", 11395).put("widthMm", 2500).put("heightMm", 3780);
        dimensions.putObject("6").put("lengthMm", 12610).put("widthMm", 2490).put("heightMm", 2870);
        dimensions.putObject("7").put("lengthMm", 12630).put("widthMm", 2495).put("heightMm", 2980);
        var small = vehicles.addObject().put("vehicleModelId", 14).put("vehicleType", "PASSENGER_CAR").put("lengthMm", 3595).put("widthMm", 1595).put("heightMm", 1460);
        vehicles.addObject().put("vehicleModelId", 15).put("vehicleType", "PASSENGER_CAR").put("lengthMm", 4845).put("widthMm", 1835).put("heightMm", 1455);
        vehicles.addObject().put("vehicleModelId", 5).put("vehicleType", "BUS").put("lengthMm", 11395).put("widthMm", 2500).put("heightMm", 3780);
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        small.put("widthMm", 1596);
        assertEquals("VEHICLE_MODEL_DIMENSIONS_MISMATCH",
                assertThrows(AdminRequestException.class, () -> adapter.verifyNativeCentered(input)).code());
        small.put("widthMm", 1595);
        truck.put("heightMm", 2981);
        assertEquals("VEHICLE_MODEL_DIMENSIONS_MISMATCH",
                assertThrows(AdminRequestException.class, () -> adapter.verifyNativeCentered(input)).code());
        truck.put("heightMm", 2980).put("vehicleModelId", 999);
        assertEquals("UNMAPPED_VEHICLE_TYPE",
                assertThrows(AdminRequestException.class, () -> adapter.verifyNativeCentered(input)).code());
        vehicles.removeAll();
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
