package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PlacementDiagnosticReplayTest {
    @Test void removesPersonalFieldsAndKeepsEngineFields() {
        var json = new ObjectMapper();
        var input = json.readTree("""
                {"voyageId":1252,"voyageStopId":6243,"executionMode":"FINAL",
                 "password":"secret","vessel":{"description":"SYNTHETIC example","lengthMm":56470},
                 "decks":[],"route":[{"id":6243,"stopOrder":1,"portName":"private"}],
                 "vehicles":[{"id":11937,"lengthMm":3595,"actualWeightKg":1300,
                   "plateNumber":"private","memberEmail":"private"}],
                 "fullManifest":[{"id":11937,"lengthMm":3595}]}
                """);
        var clean = PlacementDiagnosticFiles.sanitize(json, input);
        assertFalse(clean.has("password"));
        assertFalse(clean.path("vehicles").get(0).has("plateNumber"));
        assertFalse(clean.path("vehicles").get(0).has("memberEmail"));
        assertFalse(clean.path("route").get(0).has("portName"));
        assertEquals(11937, clean.path("vehicles").get(0).path("id").asLong());
        assertEquals(1300, clean.path("vehicles").get(0).path("actualWeightKg").asInt());
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RAMPWAY_DIAGNOSTIC_FILE", matches=".+")
    void replayLocalFileWithoutDatabase() throws Exception {
        var file = Path.of(System.getenv("RAMPWAY_DIAGNOSTIC_FILE")).toAbsolutePath();
        var json = new ObjectMapper();
        var document = json.readTree(Files.readString(file));
        assertEquals(1, document.path("schemaVersion").asInt());
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var comparison = adapter.diagnose(document.path("input"));
        var report = json.createObjectNode();
        for (String key : new String[]{"schemaVersion","capturedAt","requestedMode","executionMode","voyageId","stopId"})
            report.set(key, document.path(key));
        report.set("comparison", comparison);
        Files.writeString(file.resolveSibling(file.getFileName() + ".comparison.json"),
                json.writeValueAsString(report));
        assertTrue(comparison.isObject());
    }
}
