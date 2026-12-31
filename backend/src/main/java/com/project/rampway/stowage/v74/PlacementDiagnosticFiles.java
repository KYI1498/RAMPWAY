package com.project.rampway.stowage.v74;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** Local replay files contain only fields consumed by the placement contract. */
public final class PlacementDiagnosticFiles {
    private static final Set<String> VEHICLE = Set.of("id", "vehicleModelId", "vehicleType",
            "lengthMm", "widthMm", "heightMm", "weightKg", "actualWeightKg", "boardingStopOrder",
            "alightingStopOrder", "status", "yardState", "allocatedSpacePool");
    private static final Set<String> GEOMETRY = Set.of("id", "lengthMm", "widthMm", "heightMm",
            "depthMm", "maxTotalLoadKg", "maxVehicleWeightKg", "maxWeightKg", "usableVehicleAreaMm2",
            "layoutData", "protectedVehicleZones", "profile", "unit", "virtual_deck", "coordinate_system",
            "origin", "x_axis", "y_axis", "z_axis", "boundary", "parking_boundary", "height_zones",
            "z_min_mm", "z_max_mm", "max_height_mm", "x_min_mm", "x_max_mm", "obstacles", "type",
            "exclusion_zone", "clearance", "vehicle_mm", "wall_mm", "front_mm", "rear_mm",
            "casing_side_mm", "casing_entrance_mm", "restricted_zones", "lanes", "lane_policy",
            "require_path_validation", "require_swept_footprint_validation", "ramps", "position",
            "x_center_mm", "z_mm", "center_x_mm", "width_mm", "z_start_mm", "z_end_mm",
            "ramp_visual_status", "areas", "usable_parking_area_mm2", "bow_parking_area_mm2",
            "stern_parking_area_mm2", "weight_budget", "vehicle_limit_kg", "basis", "zones",
            "WHITELIST", "ISLAND_RESIDENT", "v74", "sourceContract", "profileId", "geometryFingerprint",
            "coordinateContract", "capRatio", "areaBasis", "vehicleTypes");

    private PlacementDiagnosticFiles() {}

    public static ObjectNode sanitize(ObjectMapper json, JsonNode input) {
        var out = json.createObjectNode();
        for (String key : Set.of("voyageStopId", "voyageId", "vesselId", "currentStopOrder", "executionMode"))
            scalar(out, input, key);
        var vessel = out.putObject("vessel");
        for (String key : Set.of("id", "lengthMm", "widthMm", "depthMm", "maxTotalLoadKg", "maxVehicleWeightKg"))
            scalar(vessel, input.path("vessel"), key);
        if (input.path("vessel").path("description").asString("").toUpperCase(java.util.Locale.ROOT).contains("SYNTHETIC"))
            vessel.put("description", "SYNTHETIC");
        var decks = out.putArray("decks");
        for (var deck : input.path("decks")) decks.add(geometry(json, deck));
        var route = out.putArray("route");
        for (var visit : input.path("route")) {
            var row = route.addObject();
            scalar(row, visit, "id"); scalar(row, visit, "stopOrder");
        }
        for (String key : Set.of("vehicles", "fullManifest")) {
            var rows = out.putArray(key);
            for (var vehicle : input.path(key)) {
                var row = rows.addObject();
                for (String field : VEHICLE) scalar(row, vehicle, field);
            }
        }
        if (!input.path("segmentRevisions").isMissingNode()) {
            var revisions = out.putArray("segmentRevisions");
            for (var revision : input.path("segmentRevisions")) {
                var row = revisions.addObject();
                scalar(row, revision, "segmentId"); scalar(row, revision, "revision");
            }
        }
        if (!input.path("retainedPositions").isMissingNode()) {
            var positions = out.putObject("retainedPositions");
            for (var entry : input.path("retainedPositions").properties()) {
                if (!entry.getKey().matches("[0-9]+")) continue;
                var row = positions.putObject(entry.getKey());
                for (String key : Set.of("deckId", "xMm", "yMm", "rotationDeg")) scalar(row, entry.getValue(), key);
            }
        }
        return out;
    }

    private static void scalar(ObjectNode target, JsonNode source, String key) {
        var value = source.path(key);
        if (value.isNumber() || value.isBoolean() || value.isString()) target.set(key, value);
    }

    private static JsonNode geometry(ObjectMapper json, JsonNode node) {
        if (node.isArray()) {
            var array = json.createArrayNode();
            for (var child : node) array.add(geometry(json, child));
            return array;
        }
        if (!node.isObject()) return node;
        var result = json.createObjectNode();
        for (var field : node.properties()) {
            String key = field.getKey();
            // Vehicle type mappings have numeric model IDs as keys.
            if (GEOMETRY.contains(key) || key.matches("[0-9]+"))
                result.set(key, geometry(json, field.getValue()));
        }
        return result;
    }

    public static Path write(ObjectMapper json, JsonNode input, String requestedMode) throws IOException {
        var captured = Instant.now();
        var document = json.createObjectNode();
        document.put("schemaVersion", 1).put("capturedAt", captured.toString())
                .put("requestedMode", requestedMode)
                .put("voyageId", input.path("voyageId").asLong())
                .put("stopId", input.path("voyageStopId").asLong())
                .put("executionMode", input.path("executionMode").asString());
        document.set("input", sanitize(json, input));
        Path directory = Path.of(System.getProperty("rampway.diagnostics.dir", "build/reports/stowage-diagnostics"))
                .toAbsolutePath().normalize();
        Files.createDirectories(directory);
        Path file = directory.resolve("placement-" + document.path("voyageId").asLong() + "-"
                + document.path("stopId").asLong() + "-" + UUID.randomUUID() + ".json");
        Files.writeString(file, json.writeValueAsString(document), StandardOpenOption.CREATE_NEW);
        return file;
    }
}
