package com.project.rampway.placement.admin.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class PlacementAreaAllocationPolicyTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void currentStopCanUseOnlyUnusedWhitelistSpaceForGeneralVehicles() throws Exception {
        assertNull(check(0, manifest(vehicle(1, 0, 1, "GENERAL")), placements(1)));
        var tooMuchGeneral = new JsonNode[17];
        for (int i = 0; i < tooMuchGeneral.length; i++) tooMuchGeneral[i] = vehicle(i + 1, 0, 1, "GENERAL");
        assertEquals("GENERAL", check(0, manifest(tooMuchGeneral), placements(ids(1, 17))).pool());
    }

    @Test
    void whitelistUseReducesReleasedBalanceAndDoesNotCreateAnExtraTenPercent() throws Exception {
        var rows = manifest(concat(vehicle(1, 0, 1, "WHITELIST", 100), generalVehicles(2, 14, 0, 1)));
        assertNull(PlacementAreaAllocationPolicy.check(input(0, rows), placements(ids(1, 15))));
        var tooMuch = manifest(concat(vehicle(1, 0, 1, "WHITELIST", 100), generalVehicles(2, 15, 0, 1)));
        assertEquals("GENERAL", PlacementAreaAllocationPolicy.check(input(0, tooMuch), placements(ids(1, 16))).pool());
    }

    @Test
    void futureSegmentKeepsItsTenPercentEvenWhenCurrentStopReleasesItsReserve() throws Exception {
        // 75% general use is allowed only in the current segment, not after the same vehicles remain aboard.
        var currentAndFuture = manifest(generalVehicles(1, 15, 0, 2));
        var violation = PlacementAreaAllocationPolicy.check(input(0, currentAndFuture), placements(ids(1, 15)));
        assertNotNull(violation);
        assertEquals(1, violation.segmentOrder());
        assertEquals("GENERAL", violation.pool());
    }

    @Test
    void laterStopReleasesOnlyItsOwnCurrentSegmentWhitelistReserve() throws Exception {
        var manifest = manifest(generalVehicles(1, 15, 1, 3));
        var violation = PlacementAreaAllocationPolicy.check(input(1, manifest), placements(ids(1, 15)));
        assertNotNull(violation);
        assertEquals(2, violation.segmentOrder());
        assertEquals("GENERAL", violation.pool());
    }

    @Test
    void futureConfirmedWhitelistAllocationIsProtectedAlongsideGeneralQuota() throws Exception {
        var future = manifest(concat(vehicle(1, 1, 2, "WHITELIST", 100), generalVehicles(2, 14, 1, 2)));
        assertNull(PlacementAreaAllocationPolicy.check(input(0, future), placements()));
        var overGeneral = manifest(concat(vehicle(1, 1, 2, "WHITELIST", 100), generalVehicles(2, 15, 1, 2)));
        var violation = PlacementAreaAllocationPolicy.check(input(0, overGeneral), placements());
        assertNotNull(violation);
        assertEquals(1, violation.segmentOrder());
        assertEquals("GENERAL", violation.pool());
    }

    private PlacementAreaAllocationPolicy.Violation check(int current, JsonNode manifest, JsonNode placements) throws Exception {
        return PlacementAreaAllocationPolicy.check(input(current, manifest), placements);
    }

    private JsonNode input(int current, JsonNode manifest) throws Exception {
        var input = json.createObjectNode();
        input.put("currentStopOrder", current);
        input.set("decks", json.readTree("[{\"usableVehicleAreaMm2\":1000}]"));
        input.set("route", json.readTree("[{\"stopOrder\":0},{\"stopOrder\":1},{\"stopOrder\":2},{\"stopOrder\":3}]"));
        input.set("fullManifest", manifest);
        return input;
    }

    private JsonNode manifest(JsonNode... vehicles) {
        var rows = json.createArrayNode();
        for (JsonNode vehicle : vehicles) rows.add(vehicle);
        return rows;
    }

    private JsonNode vehicle(long id, int board, int alight, String pool) throws Exception {
        return vehicle(id, board, alight, pool, 50);
    }

    private JsonNode vehicle(long id, int board, int alight, String pool, int area) throws Exception {
        return json.readTree("""
                {"id":%d,"boardingStopOrder":%d,"alightingStopOrder":%d,"status":"CONFIRMED",
                 "allocatedSpacePool":"%s","lengthMm":%d,"widthMm":1}
                """.formatted(id, board, alight, pool, area));
    }

    private JsonNode[] generalVehicles(long firstId, int count, int board, int alight) throws Exception {
        var rows = new JsonNode[count];
        for (int i = 0; i < count; i++) rows[i] = vehicle(firstId + i, board, alight, "GENERAL");
        return rows;
    }

    private JsonNode[] concat(JsonNode first, JsonNode[] rest) {
        var rows = new JsonNode[rest.length + 1];
        rows[0] = first;
        System.arraycopy(rest, 0, rows, 1, rest.length);
        return rows;
    }

    private long[] ids(long first, long last) {
        var rows = new long[Math.toIntExact(last - first + 1)];
        for (int i = 0; i < rows.length; i++) rows[i] = first + i;
        return rows;
    }

    private JsonNode placements(long... ids) {
        var rows = json.createArrayNode();
        for (long id : ids) rows.addObject().put("reservationVehicleId", id);
        return rows;
    }
}
