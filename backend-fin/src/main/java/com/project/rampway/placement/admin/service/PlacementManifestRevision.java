package com.project.rampway.placement.admin.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import tools.jackson.databind.JsonNode;

/** Stable comparison for the confirmed route manifest captured by a placement plan. */
final class PlacementManifestRevision {
    private PlacementManifestRevision() {}

    static boolean same(JsonNode capturedInput, JsonNode currentInput) {
        return manifest(capturedInput).equals(manifest(currentInput));
    }

    private static List<JsonNode> manifest(JsonNode input) {
        JsonNode rows = input.path("fullManifest");
        if (!rows.isArray()) return List.of();
        List<JsonNode> result = new ArrayList<>();
        rows.forEach(row -> result.add(row.deepCopy()));
        result.sort(Comparator.comparingLong(row -> row.path("id").asLong(Long.MAX_VALUE)));
        return List.copyOf(result);
    }
}
