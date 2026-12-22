package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.voyage.RetainedPlacementPlanner;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;

/** Synthetic scenario for the existing logical pool policy; no DB writes. */
class WhitelistScenarioTest {
    private final ObjectMapper json = new ObjectMapper();
    private final StowageEngine.Vehicle cargo = new StowageEngine.Vehicle(
            9101, VehicleType.SMALL, PriorityType.WHITELIST, 8660, 2420, 2660, 8000, 2, 4);
    private final StowageEngine.Vehicle postal = new StowageEngine.Vehicle(
            9102, VehicleType.SMALL, PriorityType.WHITELIST, 5135, 1740, 1970, 2200, 2, 4);
    private final StowageEngine.Vehicle contract = new StowageEngine.Vehicle(
            9103, VehicleType.SMALL, PriorityType.WHITELIST, 5135, 1740, 1970, 2800, 3, 4);

    @Test void logicalPoolRetainsPositionsAcrossStops() {
        ObjectNode input = json.createObjectNode().put("currentStopOrder", 2);
        input.putArray("vehicles");
        input.putObject("retainedPositions");
        var first = new RetainedPlacementPlanner(1, 2, 175277, List.of(cargo, postal), input, json);
        var solution = first.solve();
        assertNotNull(solution, "Zawol synthetic manifest");
        var positions = first.placements(solution);
        assertNull(first.validate(positions));
        ObjectNode next = json.createObjectNode().put("currentStopOrder", 3);
        next.putArray("vehicles");
        var fixed = next.putObject("retainedPositions");
        for (var p : positions) fixed.set(p.path("reservationVehicleId").asString(),
                json.createObjectNode().put("deckId", 1).put("rotationDeg", 0)
                        .set("xMm", p.path("xMm")).set("yMm", p.path("yMm")));
        var second = new RetainedPlacementPlanner(1, 3, 175277, List.of(cargo, postal, contract), next, json);
        var revised = second.solve();
        assertNotNull(revised, "Seungbong synthetic manifest");
        var result = second.placements(revised);
        assertNull(second.validate(result));
        assertEquals(2, java.util.stream.StreamSupport.stream(result.spliterator(), false)
                .filter(p -> p.path("isFixed").asBoolean()).count());
    }
}
