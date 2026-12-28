package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

/** This gate is deliberately strict: a bounded-search failure cannot satisfy the 30/30 success criterion. */
class Voyage1259Mixed30SuccessGateTest {
    @Test
    void mixedThirtyMustProduceThirtyPlacementsAndPassTheEngineReplay() throws Exception {
        var json = new ObjectMapper();
        try (InputStream source = getClass().getResourceAsStream("/placement-1259-6266-mixed30.json")) {
            assertNotNull(source, "Captured 1259/6266 input is required");
            var input = json.readTree(source).path("input");
            assertEquals(30, input.path("vehicles").size());
            var response = new V74PlacementAdapter(json, new StowageEngineService(json)).request("recommend", input);
            var candidates = response.path("candidates");
            assertEquals(1, candidates.size());
            var placements = candidates.get(0).path("placements");
            assertEquals(30, placements.size(), "A success requires all 30 current-stop vehicles");
            assertEquals(0, candidates.get(0).path("unplacedVehicles").size(), "No vehicle may be omitted");
            var expected = new HashSet<Long>();
            var actual = new HashSet<Long>();
            input.path("vehicles").forEach(v -> expected.add(v.path("id").asLong()));
            placements.forEach(p -> actual.add(p.path("reservationVehicleId").asLong()));
            assertEquals(expected, actual, "The saved candidate must contain exactly the captured vehicle set");
            var candidate = candidates.get(0);
            assertEquals(68, candidate.path("routeProof").path("events").size(),
                    "The full 34-vehicle manifest must carry its 68 replay events");
            assertEquals("VIRTUAL_DECK_GATE_ONLY", candidate.path("routeProof").path("proofScope").asString());
            assertEquals("UNVERIFIED", candidate.path("routeProof").path("physicalRampStatus").asString());
            assertFalse(candidate.path("routeProof").path("animationEligible").asBoolean());
            assertTrue(placements.findValues("unloadingOrder").stream().allMatch(value -> value.asInt() > 0),
                    "Each current placement must include the replay-derived unloading order");
        }
    }
}
