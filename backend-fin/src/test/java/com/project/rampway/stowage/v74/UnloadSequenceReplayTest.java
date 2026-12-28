package com.project.rampway.stowage.v74;

import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import java.io.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.ZonePlan.Point;

class UnloadSequenceReplayTest {
    @Test void approvedOrderCompletesAndRetryKeepsOnlyUnprocessedVehicles() throws Exception {
        try (var stream = getClass().getResourceAsStream("/stowage/unload-sequence-fixture.json")) {
            assertNotNull(stream);
            var rows = new ObjectMapper().readTree(stream);
            var active = new HashMap<Long, Car>();
            var events = new HashMap<Long, com.fasterxml.jackson.databind.JsonNode>();
            for (var row : rows) {
                long id = row.path("id").asLong();
                var spec = new StowageEngine.Vehicle(id, VehicleType.MEDIUM, PriorityType.GENERAL,
                        row.path("length").asInt(), row.path("width").asInt(), row.path("height").asInt(),
                        1500, 1, 3);
                active.put(id, new Car(spec, row.path("x").asDouble()-6400, row.path("z").asDouble(), -1, List.of()));
                events.put(id, row);
            }
            var order = events.keySet().stream().sorted(Comparator.comparingInt(id -> events.get(id).path("order").asInt())).toList();
            java.util.function.LongConsumer verify = id -> {
                var event = events.get(id);
                var points = new ArrayList<Point>();
                for (var p : event.path("points"))
                    points.add(new Point(p.path("xMm").asDouble()-6400, p.path("yMm").asDouble()));
                FreeSpaceAccess.verifyRecordedUnload(3, event.path("sequence").asInt(),
                        active.get(id), FreeSpaceAccess.Gate.defaultGate(), active.values(), points);
            };
            var blocked = assertThrows(IllegalArgumentException.class, () -> verify.accept(1));
            assertEquals("VEHICLE_CLEARANCE", blocked.getMessage());
            for (int i = 0; i < 4; i++) {
                long id = order.get(i);
                assertDoesNotThrow(() -> verify.accept(id));
                active.remove(id);
            }
            // A transient failure occurs after verification and before completion is committed.
            long interrupted = order.get(4);
            assertThrows(IllegalStateException.class, () -> {
                verify.accept(interrupted);
                throw new IllegalStateException("simulated interruption");
            });
            assertEquals(14, active.size());
            assertTrue(active.containsKey(interrupted));
            for (int i = 4; i < order.size(); i++) {
                long id = order.get(i);
                assertDoesNotThrow(() -> verify.accept(id));
                active.remove(id);
            }
            assertTrue(active.isEmpty());
        }
    }
}
