package com.project.rampway.stowage.v74;

import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;

/** Strict DB-to-V7.4 contract gate. Synthetic STERN_40 only; no fingerprint-only trust. */
@Component
public final class V74PlacementAdapter {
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
        verify(source);
        return engine.request(operation, source);
    }

    void verify(JsonNode input) {
        JsonNode vessel = input.path("vessel");
        require(integer(vessel, "lengthMm") == 56_470 && integer(vessel, "widthMm") == 13_500,
                "STERN40_VESSEL_DIMENSIONS_MISMATCH");
        require(text(vessel, "description").toUpperCase().contains("SYNTHETIC"),
                "SYNTHETIC_VESSEL_MARKER_REQUIRED");

        JsonNode decks = input.path("decks");
        require(decks.isArray() && decks.size() == 1, "STERN40_SINGLE_DECK_REQUIRED");
        JsonNode deck = decks.get(0);
        JsonNode layout = deck.path("layoutData");
        JsonNode v74 = layout.path("v74");
        BigDecimal capRatio = decimal(v74, "capRatio");
        require(capRatio.signum() > 0 && capRatio.compareTo(BigDecimal.ONE) <= 0,
                "STERN40_CAP_RATIO_INVALID");
        BigDecimal expectedCapacity = BigDecimal.valueOf(REFERENCE_KG).multiply(capRatio);
        require(integer(deck, "lengthMm") == 50_200 && integer(deck, "widthMm") == 12_800
                        && integer(deck, "heightMm") == 4_500
                        && decimal(deck, "maxWeightKg").compareTo(expectedCapacity) == 0
                        && integer(deck, "usableVehicleAreaMm2") == AREA_MM2,
                "STERN40_DECK_DIMENSIONS_OR_CAPACITY_MISMATCH");
        require(decimal(vessel, "maxTotalLoadKg").compareTo(expectedCapacity) == 0,
                "STERN40_VESSEL_CAPACITY_MISMATCH");
        require("STERN_40".equals(text(v74, "profileId"))
                        && HeightZoneProfile.STERN_40.geometryFingerprint.equals(text(v74, "geometryFingerprint"))
                        && COORDINATE_CONTRACT.equals(text(v74, "coordinateContract")),
                "STERN40_PROFILE_OR_COORDINATE_CONTRACT_MISMATCH");
        require("STERN_40".equals(text(layout, "profile")) && "mm".equals(text(layout, "unit")),
                "STERN40_PROFILE_OR_UNIT_MISMATCH");
        verifyAxes(layout.path("coordinate_system"));
        verifyBoundary(layout.path("boundary"));
        verifyHeightZones(layout.path("height_zones"));
        verifyObstacle(layout.path("obstacles"));
        verifyProtectedZones(deck.path("protectedVehicleZones"));
        verifyLanes(layout.path("lanes"));
        require("VISUAL_ONLY_NO_PHYSICAL_GEOMETRY".equals(text(layout, "ramp_visual_status"))
                        && layout.path("ramps").isArray() && layout.path("ramps").isEmpty(),
                "STERN40_PHYSICAL_RAMP_DATA_UNVERIFIED");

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
        require(total.compareTo(expectedCapacity) <= 0, "VOYAGE_WEIGHT_LIMIT_EXCEEDED");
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
                        && integer(z, "z_min_mm") == 32_400 && integer(z, "z_max_mm") == 50_200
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
                "The database geometry does not match the certified synthetic STERN_40 V7.4 contract.");
    }
}
