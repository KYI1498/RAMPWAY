package com.project.rampway.stowage.v74;

import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;

/** Strict DB-to-V7.4 contract gate. Synthetic STERN_40 only; no fingerprint-only trust. */
@Component
public final class V74PlacementAdapter {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(V74PlacementAdapter.class);
    private static final long AREA_MM2 = 324_538_000L;
    private static final long REFERENCE_KG = 175_277L;
    private static final String COORDINATE_CONTRACT = "X_FROM_PORT_6400_Y_FROM_BOW";
    private final ObjectMapper json;
    private final StowageEngineService engine;

    public V74PlacementAdapter(ObjectMapper json, StowageEngineService engine) {
        this.json = json;
        this.engine = engine;
    }

    public JsonNode request(String operation, JsonNode source) {
        JsonNode mapped = mapDemoPassengerTypes(source);
        if (isNativeCentered(mapped)) {
            verifyNativeCentered(mapped);
            return engine.request(operation, normalizeForEngine(mapped));
        }
        verify(mapped);
        return engine.request(operation, mapped);
    }

    public JsonNode diagnose(JsonNode source) {
        JsonNode mapped = mapDemoPassengerTypes(source);
        if (isNativeCentered(mapped)) {
            verifyNativeCentered(mapped);
            return engine.diagnose(normalizeForEngine(mapped));
        }
        verify(mapped);
        return engine.diagnose(mapped);
    }

    /** The same contract checks and normalization used by request(), for offline replay. */
    JsonNode engineInputForReplay(JsonNode source) {
        JsonNode mapped = mapDemoPassengerTypes(source);
        if (isNativeCentered(mapped)) {
            verifyNativeCentered(mapped);
            return normalizeForEngine(mapped);
        }
        verify(mapped);
        return mapped;
    }

    // 시연 모델은 DB별 ID가 다르므로 V7.4 계약에 제원 기반 타입을 추가한다.
    JsonNode mapDemoPassengerTypes(JsonNode source) {
        if (!(source instanceof ObjectNode input)) return source;
        ObjectNode copy = input.deepCopy();
        JsonNode decks = copy.path("decks");
        if (!decks.isArray()) return copy;
        for (JsonNode deckNode : decks) {
            if (!(deckNode instanceof ObjectNode deck)) continue;
            ObjectNode layout = object(deck.path("layoutData"));
            if (layout == null || !"STERN_40".equals(layout.path("profile").asString(""))) continue;
            ObjectNode contract = object(layout.path("v74"));
            if (contract == null) continue;
            // 서버가 만든 계약은 DB ID를 추정해 덮어쓰지 않는다.
            if ("RAMPWAY_SIGNED_VIRTUAL_V1".equals(contract.path("sourceContract").asString())) continue;
            ObjectNode types = object(contract.path("vehicleTypes"));
            if (types == null) types = contract.putObject("vehicleTypes");
            addMappedVehicleTypes(types, copy.path("vehicles"));
            addMappedVehicleTypes(types, copy.path("fullManifest"));
        }
        return copy;
    }

    private static void addMappedVehicleTypes(ObjectNode types, JsonNode vehicles) {
        addMappedVehicleTypes(types, vehicles, null);
    }

    private static void addMappedVehicleTypes(ObjectNode types, JsonNode vehicles, JsonNode contract) {
        if (!vehicles.isArray()) return;
        for (JsonNode vehicle : vehicles) {
            int id = (int) vehicle.path("vehicleModelId").asLong(-1);
            if (types.has(Integer.toString(id))) continue;
            NativeModel spec = contract == null ? nativeModel(id, vehicle) : nativeModel(id, vehicle, contract);
            if (spec != null) types.put(Integer.toString(id), spec.type());
        }
    }

    private static ObjectNode object(JsonNode node) {
        return node instanceof ObjectNode value ? value : null;
    }

    private boolean isNativeCentered(JsonNode input) {
        return "STERN_40".equals(input.path("decks").path(0).path("layoutData").path("profile").asString())
                && input.path("decks").path(0).path("layoutData").path("boundary").get(0) != null
                && input.path("decks").path(0).path("layoutData").path("boundary").get(0).get(0).asInt() == -6400;
    }

    void verifyNativeCentered(JsonNode input) {
        JsonNode vessel = input.path("vessel");
        require(integer(vessel,"lengthMm") == 56470 && integer(vessel,"widthMm") == 13500
                && integer(vessel,"depthMm") == 3000, "STERN40_VESSEL_DIMENSIONS_MISMATCH");
        JsonNode decks = input.path("decks");
        require(decks.isArray() && decks.size() == 1, "STERN40_SINGLE_DECK_REQUIRED");
        JsonNode deck = decks.get(0);
        JsonNode layout = deck.path("layoutData");
        require(integer(deck,"lengthMm") == 50200 && integer(deck,"widthMm") == 12800
                && integer(deck,"heightMm") == 4500
                && decimal(deck,"maxWeightKg").compareTo(BigDecimal.valueOf(175277)) == 0
                && integer(deck,"usableVehicleAreaMm2") == 477240000
                && decimal(vessel,"maxTotalLoadKg").compareTo(decimal(deck,"maxWeightKg")) >= 0,
                "STERN40_DECK_DIMENSIONS_OR_CAPACITY_MISMATCH");
        require("STERN_40".equals(text(layout,"profile")) && "mm".equals(text(layout,"unit")),"STERN40_PROFILE_OR_UNIT_MISMATCH");
        verifyAxes(layout.path("coordinate_system"));
        verifyPolygon(layout.path("boundary"),new int[][]{{-6400,0},{6400,0},{6400,50200},{-6400,50200}},"STERN40_BOUNDARY_MISMATCH");
        verifyPolygon(layout.path("parking_boundary"),new int[][]{{-5800,6600},{5800,6600},{5800,49600},{-5800,49600}},"STERN40_PARKING_BOUNDARY_MISMATCH");
        JsonNode zones=layout.path("height_zones");
        require(zones.isArray() && zones.size()==2,"STERN40_HEIGHT_ZONE_MISMATCH");
        require("BOW_OPEN".equals(text(zones.get(0),"id")) && integer(zones.get(0),"z_min_mm")==6600
                && integer(zones.get(0),"z_max_mm")==HeightZoneProfile.STERN_40.heightBoundaryMm
                && integer(zones.get(0),"max_height_mm")==4500
                && "STERN_RESTRICTED".equals(text(zones.get(1),"id"))
                && integer(zones.get(1),"z_min_mm")==HeightZoneProfile.STERN_40.heightBoundaryMm
                && integer(zones.get(1),"z_max_mm")==50200
                && integer(zones.get(1),"max_height_mm")==3000,"STERN40_HEIGHT_ZONE_MISMATCH");
        JsonNode obstacles=layout.path("obstacles");
        require(obstacles.isArray() && obstacles.size()==1,"STERN40_CASING_MISMATCH");
        JsonNode casing=obstacles.get(0), exclusion=casing.path("exclusion_zone");
        require("CENTER_CASING".equals(text(casing,"id")) && integer(casing,"x_min_mm")==-800
                && integer(casing,"x_max_mm")==800 && integer(casing,"z_min_mm")==42900
                && integer(casing,"z_max_mm")==49900 && integer(exclusion,"x_min_mm")==-1400
                && integer(exclusion,"x_max_mm")==1400 && integer(exclusion,"z_min_mm")==41900
                && integer(exclusion,"z_max_mm")==50200,"STERN40_CASING_MISMATCH");
        require(layout.path("lanes").isArray() && layout.path("lanes").isEmpty()
                && "DYNAMIC".equals(text(layout.path("lane_policy"),"type"))
                && layout.path("lane_policy").path("require_path_validation").asBoolean(false)
                && layout.path("lane_policy").path("require_swept_footprint_validation").asBoolean(false),
                "STERN40_LANE_POLICY_MISMATCH");
        require(layout.path("ramps").isArray() && layout.path("ramps").size()==1
                && "BOW_RAMP".equals(text(layout.path("ramps").get(0),"id"))
                && integer(layout.path("ramps").get(0),"z_mm")==0
                && integer(layout.path("ramps").get(0),"x_center_mm")==0,
                "STERN40_RAMP_MISMATCH");
        require(layout.path("areas").path("usable_parking_area_mm2").asLong()==477240000
                && layout.path("areas").path("bow_parking_area_mm2").asLong()==272832000
                && layout.path("areas").path("stern_parking_area_mm2").asLong()==204408000,
                "STERN40_AREA_MISMATCH");
        // 현재 승선 대상뿐 아니라 다음 기항지까지의 전체 목록도 같은 DB 계약으로 검증한다.
        verifyVehicleModelContract(input.path("vehicles"), layout.path("v74"));
        verifyVehicleModelContract(input.path("fullManifest"), layout.path("v74"));
    }

    private record NativeModel(String type, int length, int width, int height) {}

    // DB 차량 모델과 V7.4 유형의 명시적 계약. 제원도 함께 확인한다.
    private static NativeModel nativeModel(int id, JsonNode vehicle) {
        NativeModel registered = switch (id) {
            case 1 -> new NativeModel("MEDIUM", 5460, 1900, 1495);
            case 2 -> new NativeModel("TRUCK_5T", 8660, 2420, 2660);
            case 3 -> new NativeModel("TRUCK_1T", 5135, 1740, 1970);
            case 4 -> new NativeModel("TRACK", 4855, 2310, 2915);
            case 5 -> new NativeModel("BUS", 11395, 2500, 3780);
            case 6 -> new NativeModel("TRUCK_18T", 12610, 2490, 2870);
            case 7 -> new NativeModel("TRUCK_25T", 12630, 2495, 2980);
            default -> null;
        };
        if (registered != null) return registered;

        // 시연용 모델은 DB마다 ID가 달라 정확한 승용차 제원으로만 식별한다.
        if (!"PASSENGER_CAR".equals(vehicle.path("vehicleType").asString(""))) return null;
        int length = (int) integer(vehicle, "lengthMm");
        int width = (int) integer(vehicle, "widthMm");
        int height = (int) integer(vehicle, "heightMm");
        if (length == 3595 && width == 1595 && height == 1460) {
            return new NativeModel("SMALL", length, width, height);
        }
        // 등록 차량의 실제 제원을 유지하면서 V7.4 소형·중형 분류에 연결한다.
        if (length == 3595 && width == 1595 && height == 1485) {
            return new NativeModel("SMALL", length, width, height);
        }
        if (length == 4845 && width == 1835 && height == 1455) {
            return new NativeModel("MEDIUM", length, width, height);
        }
        if ((length == 4910 || length == 4905) && width == 1860 && height == 1445) {
            return new NativeModel("MEDIUM", length, width, height);
        }
        return null;
    }

    // Seeded model IDs can differ between databases. Resolve them through the
    // server-built model contract, then verify dimensions at the call site.
    private static NativeModel nativeModel(int id, JsonNode vehicle, JsonNode contract) {
        if ("RAMPWAY_SIGNED_VIRTUAL_V1".equals(contract.path("sourceContract").asString())) {
            try {
                var type = VehicleType.valueOf(contract.path("vehicleTypes").path(Integer.toString(id)).asString(""));
                if (!V74VehicleModelClassifier.compatible(type, vehicle.path("vehicleType").asString(""))) return null;
                JsonNode dimensions = contract.path("vehicleDimensions").path(Integer.toString(id));
                if (!dimensions.isObject()) return null;
                int length = Math.toIntExact(integer(dimensions, "lengthMm"));
                int width = Math.toIntExact(integer(dimensions, "widthMm"));
                int height = Math.toIntExact(integer(dimensions, "heightMm"));
                if (length <= 0 || width <= 0 || height <= 0) return null;
                return new NativeModel(type.name(), length, width, height);
            } catch (IllegalArgumentException | ArithmeticException invalid) {
                return null;
            }
        }
        // 명시적 DB 계약이 없는 구형 입력에만 기존 고정 매핑을 사용한다.
        return nativeModel(id, vehicle);
    }

    private void verifyPolygon(JsonNode polygon,int[][] expected,String code){
        require(polygon.isArray() && polygon.size()==expected.length,code);
        for(int i=0;i<expected.length;i++){
            JsonNode point=polygon.get(i);
            require(point.isArray() && point.size()==2 && point.get(0).asInt(Integer.MIN_VALUE)==expected[i][0]
                    && point.get(1).asInt(Integer.MIN_VALUE)==expected[i][1],code);
        }
    }

    private JsonNode normalizeForEngine(JsonNode source) {
        ObjectNode copy=(ObjectNode)source.deepCopy();
        ObjectNode vessel=(ObjectNode)copy.path("vessel");
        vessel.put("maxTotalLoadKg",175277).put("description","SYNTHETIC CERTIFIED STERN_40");
        ObjectNode deck=(ObjectNode)copy.path("decks").get(0);
        deck.put("usableVehicleAreaMm2",324538000);
        ObjectNode layout=(ObjectNode)deck.path("layoutData");
        ObjectNode v74=layout.putObject("v74");
        v74.put("profileId","STERN_40").put("geometryFingerprint",HeightZoneProfile.STERN_40.geometryFingerprint)
                .put("coordinateContract",COORDINATE_CONTRACT).put("capRatio",1.0).put("areaBasis","V74_FIXED_GRID");
        ObjectNode types=v74.putObject("vehicleTypes");
        JsonNode sourceContract = source.path("decks").get(0).path("layoutData").path("v74");
        addMappedVehicleTypes(types, source.path("vehicles"), sourceContract);
        addMappedVehicleTypes(types, source.path("fullManifest"), sourceContract);
        layout.set("boundary",json.readTree("[[0,0],[12800,0],[12800,50200],[0,50200]]"));
        layout.set("height_zones",json.readTree("[{\"id\":\"STERN_RESTRICTED\",\"z_min_mm\":30120,\"z_max_mm\":50200,\"max_height_mm\":3000}]"));
        layout.set("obstacles",json.readTree("[{\"id\":\"ENGINE_CASING\",\"type\":\"CASING\",\"x_min_mm\":5600,\"x_max_mm\":7200,\"z_min_mm\":42900,\"z_max_mm\":49900,\"exclusion_zone\":{\"x_min_mm\":5000,\"x_max_mm\":7800,\"z_min_mm\":41900,\"z_max_mm\":50200}}]"));
        layout.set("lanes",json.readTree("[{\"center_x_mm\":3310,\"width_mm\":2490,\"z_start_mm\":6600,\"z_end_mm\":24000},{\"center_x_mm\":6400,\"width_mm\":2490,\"z_start_mm\":6600,\"z_end_mm\":24000},{\"center_x_mm\":9490,\"width_mm\":2490,\"z_start_mm\":6600,\"z_end_mm\":24000},{\"center_x_mm\":1550,\"width_mm\":1900,\"z_start_mm\":24000,\"z_end_mm\":49600},{\"center_x_mm\":4050,\"width_mm\":1900,\"z_start_mm\":24000,\"z_end_mm\":49600},{\"center_x_mm\":8750,\"width_mm\":1900,\"z_start_mm\":24000,\"z_end_mm\":49600},{\"center_x_mm\":11250,\"width_mm\":1900,\"z_start_mm\":24000,\"z_end_mm\":49600}]"));
        // The virtual placement engine uses its own full-width gate. Preserve the
        // registered DB ramp in the normalized frame for live geometry checks.
        JsonNode sourceLayout=source.path("decks").get(0).path("layoutData");
        layout.set("ramps",RegisteredRampGeometry.centeredToEngine(sourceLayout,json));
        layout.put("ramp_visual_status",RegisteredRampGeometry.read(layout)==null
                ? "VISUAL_ONLY_NO_PHYSICAL_GEOMETRY" : "GEOMETRY_ONLY_UNVERIFIED");
        ObjectNode protectedZones=deck.putObject("protectedVehicleZones");
        protectedZones.put("basis","V74_CASING_CLEARANCE");
        protectedZones.set("zones",json.readTree("[{\"id\":\"CASING_CLEARANCE\",\"x_min_mm\":5000,\"x_max_mm\":7800,\"z_min_mm\":41900,\"z_max_mm\":50200}]"));
        // 엔진 좌표계로 변환한 뒤에도 모델 검증에는 원본 DB 계약을 사용한다.
        verify(copy, sourceContract);
        return copy;
    }

    void verify(JsonNode input) {
        verify(input, null);
    }

    private void verify(JsonNode input, JsonNode modelContract) {
        JsonNode vessel = input.path("vessel");
        require(integer(vessel, "lengthMm") == 56_470 && integer(vessel, "widthMm") == 13_500,
                "STERN40_VESSEL_DIMENSIONS_MISMATCH");
        JsonNode decks = input.path("decks");
        require(decks.isArray() && decks.size() == 1, "STERN40_SINGLE_DECK_REQUIRED");
        JsonNode deck = decks.get(0);
        JsonNode layout = deck.path("layoutData");
        JsonNode v74 = layout.path("v74");
        boolean signedVirtual = "RAMPWAY_SIGNED_VIRTUAL_V1".equals(v74.path("sourceContract").asString());
        if (!signedVirtual) {
            require(vessel.path("description").asString("").toUpperCase().contains("SYNTHETIC"),
                    "SYNTHETIC_VESSEL_MARKER_REQUIRED");
        }
        BigDecimal capRatio = decimal(v74, "capRatio");
        require(capRatio.signum() > 0 && capRatio.compareTo(BigDecimal.ONE) <= 0,
                "STERN40_CAP_RATIO_INVALID");
        BigDecimal expectedCapacity = BigDecimal.valueOf(REFERENCE_KG).multiply(capRatio);
        require(integer(deck, "lengthMm") == 50_200 && integer(deck, "widthMm") == 12_800
                        && integer(deck, "heightMm") == 4_500
                        && decimal(deck, "maxWeightKg").compareTo(expectedCapacity) == 0
                        && integer(deck, "usableVehicleAreaMm2") == AREA_MM2,
                "STERN40_DECK_DIMENSIONS_OR_CAPACITY_MISMATCH");
        if (signedVirtual) {
            require(layout.path("virtual_deck").asBoolean(false)
                            && decimal(vessel, "maxTotalLoadKg").compareTo(expectedCapacity) >= 0
                            && decimal(layout.path("weight_budget"), "vehicle_limit_kg").compareTo(expectedCapacity) == 0,
                    "STERN40_VESSEL_CAPACITY_MISMATCH");
        } else {
            require(decimal(vessel, "maxTotalLoadKg").compareTo(expectedCapacity) == 0,
                    "STERN40_VESSEL_CAPACITY_MISMATCH");
        }
        require("STERN_40".equals(text(v74, "profileId"))
                        && HeightZoneProfile.STERN_40.geometryFingerprint.equals(text(v74, "geometryFingerprint"))
                        && COORDINATE_CONTRACT.equals(text(v74, "coordinateContract")),
                "STERN40_PROFILE_OR_COORDINATE_CONTRACT_MISMATCH");
        require("STERN_40".equals(text(layout, "profile")) && "mm".equals(text(layout, "unit")),
                "STERN40_PROFILE_OR_UNIT_MISMATCH");
        verifyAxes(layout.path("coordinate_system"));
        // 정규화된 형상과 모델 계약은 별도로 검증해 DB별 모델 ID 충돌을 방지한다.
        JsonNode vehicleContract = modelContract != null
                && "RAMPWAY_SIGNED_VIRTUAL_V1".equals(modelContract.path("sourceContract").asString())
                ? modelContract : v74;
        verifyVehicleModelContract(input.path("vehicles"), vehicleContract);
        verifyVehicleModelContract(input.path("fullManifest"), vehicleContract);
        if (signedVirtual) {
            verifySignedVirtualLayout(layout, deck.path("protectedVehicleZones"));
        } else {
            verifyBoundary(layout.path("boundary"));
            verifyHeightZones(layout.path("height_zones"));
            verifyObstacle(layout.path("obstacles"));
            verifyProtectedZones(deck.path("protectedVehicleZones"));
            verifyLanes(layout.path("lanes"));
            // Legacy virtual inputs may lack ramp dimensions. A populated ramp
            // must be valid in the normalized port-origin coordinate frame.
            boolean virtualOnly="VISUAL_ONLY_NO_PHYSICAL_GEOMETRY".equals(text(layout,"ramp_visual_status"));
            boolean registered="GEOMETRY_ONLY_UNVERIFIED".equals(text(layout,"ramp_visual_status"))
                    && RegisteredRampGeometry.read(layout)!=null;
            require(layout.path("ramps").isArray() && (virtualOnly || registered),
                    "STERN40_RAMP_GEOMETRY_INVALID");
        }

        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode vehicle : input.path("vehicles")) {
            BigDecimal weight = decimal(vehicle, "weightKg");
            require(weight.signum() > 0, "VEHICLE_WEIGHT_INVALID");
            if ("FINAL".equals(text(input, "executionMode"))
                    && integer(vehicle, "boardingStopOrder") == integer(input, "currentStopOrder")) {
                weight = decimal(vehicle, "actualWeightKg");
            }
            require(weight.signum() > 0 && weight.compareTo(decimal(vessel, "maxVehicleWeightKg")) <= 0,
                    "VEHICLE_WEIGHT_LIMIT_EXCEEDED");
            total = total.add(weight);
        }
        if (signedVirtual) {
            JsonNode route = input.path("route");
            require(route.isArray() && route.size() > 1, "ROUTE_REQUIRED");
            for (JsonNode stop : route) {
                long order = integer(stop, "stopOrder");
                BigDecimal onboard = BigDecimal.ZERO;
                for (JsonNode vehicle : input.path("vehicles")) {
                    if (integer(vehicle, "boardingStopOrder") <= order
                            && order < integer(vehicle, "alightingStopOrder")) {
                        String weightField = "FINAL".equals(text(input, "executionMode"))
                                && integer(vehicle, "boardingStopOrder") == integer(input, "currentStopOrder")
                                ? "actualWeightKg" : "weightKg";
                        onboard = onboard.add(decimal(vehicle, weightField));
                    }
                }
                require(onboard.compareTo(expectedCapacity) <= 0, "VOYAGE_WEIGHT_LIMIT_EXCEEDED");
            }
        } else {
            require(total.compareTo(expectedCapacity) <= 0, "VOYAGE_WEIGHT_LIMIT_EXCEEDED");
        }
    }

    static void verifyVehicleModelContract(JsonNode vehicles, JsonNode v74) {
        if (!vehicles.isArray()) return;
        for (JsonNode vehicle : vehicles) {
            int modelId = (int) integer(vehicle, "vehicleModelId");
            NativeModel model = nativeModel(modelId, vehicle, v74);
            if (model == null) throw unmapped(vehicle);
            String configuredType = v74.path("vehicleTypes").path(Integer.toString(modelId)).asString("");
            require(configuredType.isEmpty() || model.type().equals(configuredType),
                    "VEHICLE_TYPE_CONTRACT_MISMATCH");
            require(integer(vehicle, "lengthMm") == model.length()
                            && integer(vehicle, "widthMm") == model.width()
                            && integer(vehicle, "heightMm") == model.height(),
                    "VEHICLE_MODEL_DIMENSIONS_MISMATCH");
        }
    }

    // DB의 중심 원점 좌표를 사용하는 가상 갑판을 엔진의 동일한 물리 범위로 검증한다.
    private void verifySignedVirtualLayout(JsonNode layout, JsonNode protectedZones) {
        JsonNode boundary = layout.path("boundary");
        int[][] expected = {{-6400, 0}, {6400, 0}, {6400, 50200}, {-6400, 50200}};
        require(boundary.isArray() && boundary.size() == expected.length, "STERN40_BOUNDARY_MISMATCH");
        for (int i = 0; i < expected.length; i++) {
            JsonNode p = boundary.get(i);
            require(p.isArray() && p.size() == 2 && p.get(0).asInt(Integer.MIN_VALUE) == expected[i][0]
                            && p.get(1).asInt(Integer.MIN_VALUE) == expected[i][1],
                    "STERN40_BOUNDARY_MISMATCH");
        }
        JsonNode parking = layout.path("parking_boundary");
        int[][] parkingExpected = {{-5800, 6600}, {5800, 6600}, {5800, 49600}, {-5800, 49600}};
        require(parking.isArray() && parking.size() == 4, "STERN40_PARKING_BOUNDARY_MISMATCH");
        for (int i = 0; i < parkingExpected.length; i++) {
            JsonNode p = parking.get(i);
            require(p.isArray() && p.size() == 2 && p.get(0).asInt(Integer.MIN_VALUE) == parkingExpected[i][0]
                            && p.get(1).asInt(Integer.MIN_VALUE) == parkingExpected[i][1],
                    "STERN40_PARKING_BOUNDARY_MISMATCH");
        }
        JsonNode zones = layout.path("height_zones");
        require(zones.isArray() && zones.size() == 2, "STERN40_HEIGHT_ZONE_MISMATCH");
        JsonNode bow = zones.get(0), stern = zones.get(1);
        require("BOW_OPEN".equals(text(bow, "id")) && integer(bow, "z_min_mm") == 6600
                        && integer(bow, "z_max_mm") == HeightZoneProfile.STERN_40.heightBoundaryMm
                        && integer(bow, "max_height_mm") == 4500
                        && "STERN_RESTRICTED".equals(text(stern, "id"))
                        && integer(stern, "z_min_mm") == HeightZoneProfile.STERN_40.heightBoundaryMm
                        && integer(stern, "z_max_mm") == 50200
                        && integer(stern, "max_height_mm") == 3000, "STERN40_HEIGHT_ZONE_MISMATCH");
        JsonNode obstacles = layout.path("obstacles");
        require(obstacles.isArray() && obstacles.size() == 1, "STERN40_OBSTACLE_MISMATCH");
        JsonNode c = obstacles.get(0), e = c.path("exclusion_zone");
        require("CENTER_CASING".equals(text(c, "id")) && "CASING".equals(text(c, "type"))
                        && integer(c, "x_min_mm") == -800 && integer(c, "x_max_mm") == 800
                        && integer(c, "z_min_mm") == 42900 && integer(c, "z_max_mm") == 49900,
                "STERN40_CASING_MISMATCH");
        require(integer(e, "x_min_mm") == -1400 && integer(e, "x_max_mm") == 1400
                        && integer(e, "z_min_mm") == 41900 && integer(e, "z_max_mm") == 50200,
                "STERN40_CASING_CLEARANCE_MISMATCH");
        JsonNode clearance = layout.path("clearance");
        for (String key : new String[]{"vehicle_mm", "wall_mm", "front_mm", "rear_mm", "casing_side_mm"})
            require(integer(clearance, key) == 600, "STERN40_CLEARANCE_MISMATCH");
        require(integer(clearance, "casing_entrance_mm") == 1000, "STERN40_CLEARANCE_MISMATCH");
        JsonNode restricted = layout.path("restricted_zones");
        require(restricted.isArray() && restricted.size() == 1
                        && "BOW_MOVEMENT_ZONE".equals(text(restricted.get(0), "id"))
                        && integer(restricted.get(0), "x_min_mm") == -6400
                        && integer(restricted.get(0), "x_max_mm") == 6400
                        && integer(restricted.get(0), "z_min_mm") == 0
                        && integer(restricted.get(0), "z_max_mm") == 6000, "STERN40_MOVEMENT_ZONE_MISMATCH");
        JsonNode lanes = layout.path("lanes");
        require(lanes.isArray() && lanes.isEmpty()
                        && "DYNAMIC".equals(text(layout.path("lane_policy"), "type"))
                        && layout.path("lane_policy").path("require_swept_footprint_validation").asBoolean(false),
                "STERN40_LANE_POLICY_MISMATCH");
        require(protectedZones.path("WHITELIST").isArray() && protectedZones.path("WHITELIST").isEmpty()
                        && protectedZones.path("ISLAND_RESIDENT").isArray()
                        && protectedZones.path("ISLAND_RESIDENT").isEmpty(), "STERN40_PROTECTED_ZONES_MISMATCH");
        JsonNode ramps = layout.path("ramps");
        require(ramps.isArray() && ramps.size() == 1 && "BOW_CENTER".equals(text(ramps.get(0), "position"))
                        && integer(ramps.get(0), "x_center_mm") == 0 && integer(ramps.get(0), "z_mm") == 0,
                "STERN40_PHYSICAL_RAMP_DATA_UNVERIFIED");
    }

    private void verifyAxes(JsonNode axes) {
        require(axes.isObject() && axes.path("origin").isArray() && axes.path("origin").size() == 3
                        && axes.path("origin").get(0).asInt(-1) == 0
                        && axes.path("origin").get(1).asInt(-1) == 0
                        && axes.path("origin").get(2).asInt(-1) == 0
                        && "TRANSVERSE".equals(text(axes, "x_axis"))
                        && "HEIGHT".equals(text(axes, "y_axis"))
                        && "BOW_TO_STERN".equals(text(axes, "z_axis")),
                "STERN40_AXIS_CONTRACT_MISMATCH");
    }

    private void verifyBoundary(JsonNode boundary) {
        require(boundary.isArray() && boundary.size() == 4, "STERN40_BOUNDARY_MISMATCH");
        int[][] expected = {{0, 0}, {12_800, 0}, {12_800, 50_200}, {0, 50_200}};
        for (int i = 0; i < expected.length; i++) {
            JsonNode point = boundary.get(i);
            require(point.isArray() && point.size() == 2
                            && point.get(0).asInt(Integer.MIN_VALUE) == expected[i][0]
                            && point.get(1).asInt(Integer.MIN_VALUE) == expected[i][1],
                    "STERN40_BOUNDARY_MISMATCH");
        }
    }

    private void verifyHeightZones(JsonNode zones) {
        require(zones.isArray() && zones.size() == 1, "STERN40_HEIGHT_ZONE_MISMATCH");
        JsonNode z = zones.get(0);
        require("STERN_RESTRICTED".equals(text(z, "id"))
                        && integer(z, "z_min_mm") == HeightZoneProfile.STERN_40.heightBoundaryMm && integer(z, "z_max_mm") == 50_200
                        && integer(z, "max_height_mm") == 3_000,
                "STERN40_HEIGHT_ZONE_MISMATCH");
    }

    private void verifyObstacle(JsonNode obstacles) {
        require(obstacles.isArray() && obstacles.size() == 1, "STERN40_OBSTACLE_MISMATCH");
        JsonNode c = obstacles.get(0);
        require("ENGINE_CASING".equals(text(c, "id"))
                        && integer(c, "x_min_mm") == 5_600 && integer(c, "x_max_mm") == 7_200
                        && integer(c, "z_min_mm") == 42_900 && integer(c, "z_max_mm") == 49_900,
                "STERN40_CASING_MISMATCH");
        JsonNode exclusion = c.path("exclusion_zone");
        require(integer(exclusion, "x_min_mm") == 5_000 && integer(exclusion, "x_max_mm") == 7_800
                        && integer(exclusion, "z_min_mm") == 41_900 && integer(exclusion, "z_max_mm") == 50_200,
                "STERN40_CASING_CLEARANCE_MISMATCH");
    }

    private void verifyProtectedZones(JsonNode protectedZones) {
        JsonNode zones = protectedZones.path("zones");
        require("V74_CASING_CLEARANCE".equals(text(protectedZones, "basis"))
                        && zones.isArray() && zones.size() == 1,
                "STERN40_PROTECTED_ZONES_MISMATCH");
        JsonNode z = zones.get(0);
        require("CASING_CLEARANCE".equals(text(z, "id"))
                        && integer(z, "x_min_mm") == 5_000 && integer(z, "x_max_mm") == 7_800
                        && integer(z, "z_min_mm") == 41_900 && integer(z, "z_max_mm") == 50_200,
                "STERN40_PROTECTED_ZONES_MISMATCH");
    }

    private void verifyLanes(JsonNode lanes) {
        int[][] expected = {
                {3_310, 2_490, 6_600, 24_000}, {6_400, 2_490, 6_600, 24_000},
                {9_490, 2_490, 6_600, 24_000}, {1_550, 1_900, 24_000, 49_600},
                {4_050, 1_900, 24_000, 49_600}, {8_750, 1_900, 24_000, 49_600},
                {11_250, 1_900, 24_000, 49_600}};
        require(lanes.isArray() && lanes.size() == expected.length, "STERN40_LANE_GRID_MISMATCH");
        for (int i = 0; i < expected.length; i++) {
            JsonNode lane = lanes.get(i);
            require(integer(lane, "center_x_mm") == expected[i][0]
                            && integer(lane, "width_mm") == expected[i][1]
                            && integer(lane, "z_start_mm") == expected[i][2]
                            && integer(lane, "z_end_mm") == expected[i][3],
                    "STERN40_LANE_GRID_MISMATCH");
        }
    }

    private static long integer(JsonNode node, String key) {
        JsonNode value = node.path(key);
        require(value.isIntegralNumber() && value.canConvertToLong(), "STERN40_GEOMETRY_FIELD_MISSING:" + key);
        return value.asLong();
    }

    private static String text(JsonNode node, String key) {
        require(node.path(key).isString(), "STERN40_GEOMETRY_FIELD_MISSING:" + key);
        return node.path(key).asString();
    }

    private static BigDecimal decimal(JsonNode node, String key) {
        require(node.path(key).isNumber(), "STERN40_GEOMETRY_FIELD_MISSING:" + key);
        return node.path(key).decimalValue();
    }

    private static void require(boolean valid, String code) {
        if (!valid) throw new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, code,
                switch (code) {
                    case "UNMAPPED_VEHICLE_TYPE" -> "V7.4에 등록된 차량 모델 매핑이 없습니다.";
                    case "VEHICLE_MODEL_DIMENSIONS_MISMATCH" -> "차량 제원이 V7.4 모델 계약과 다릅니다.";
                    default -> "DB 형상 또는 제원이 V7.4 STERN_40 계약과 다릅니다.";
                });
    }

    private static AdminRequestException unmapped(JsonNode vehicle) {
        String modelId = diagnosticValue(vehicle.path("vehicleModelId"));
        String vehicleId = diagnosticValue(vehicle.path("id"));
        String type = vehicle.path("vehicleType").asString("missing");
        log.warn("V7.4 차량 매핑 실패 vehicleModelId={}, vehicleId={}, vehicleType={}", modelId, vehicleId, type);
        return new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, "UNMAPPED_VEHICLE_TYPE",
                "V7.4 차량 모델 분류를 확인할 수 없습니다. vehicleModelId=" + modelId
                        + ", vehicleId=" + vehicleId + ", vehicleType=" + type,
                java.util.Map.of("vehicleModelId", modelId, "vehicleId", vehicleId, "vehicleType", type));
    }

    private static String diagnosticValue(JsonNode value) {
        if (value.isIntegralNumber()) return value.toString();
        return value.asString("missing");
    }
}

