package com.project.rampway.placement.admin.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class PlacementManifestRevisionTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void ignoresDatabaseRowOrderButDetectsAnArrivalAddedAfterDraftCreation() throws Exception {
        var captured = json.readTree("""
                {"fullManifest":[{"id":2,"status":"RESERVED"},{"id":1,"status":"CHECKED_IN"}]}
                """);
        var sameRowsReordered = json.readTree("""
                {"fullManifest":[{"id":1,"status":"CHECKED_IN"},{"id":2,"status":"RESERVED"}]}
                """);
        var withNewArrival = json.readTree("""
                {"fullManifest":[{"id":1,"status":"CHECKED_IN"},{"id":2,"status":"RESERVED"},{"id":3,"status":"CHECKED_IN"}]}
                """);

        assertTrue(PlacementManifestRevision.same(captured, sameRowsReordered));
        assertFalse(PlacementManifestRevision.same(captured, withNewArrival));
    }

    @Test
    void detectsAnAlightedVehicleRemovedFromTheCurrentManifest() throws Exception {
        var captured = json.readTree("{\"fullManifest\":[{\"id\":1,\"status\":\"LOADED\"}]}");
        var unloaded = json.readTree("{\"fullManifest\":[]}");
        assertFalse(PlacementManifestRevision.same(captured, unloaded));
    }
}
