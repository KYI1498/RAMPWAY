package com.project.rampway.stowage.v74;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.ZonePlan.Point;

class LiveUnloadPathTest {
    private Car car(long id, double z) {
        var spec = new StowageEngine.Vehicle(id, VehicleType.MEDIUM, PriorityType.GENERAL,
                4000, 1800, 1500, 1500, 1, 2);
        return new Car(spec, 0, z, -1, List.of());
    }

    private void verify(Car target, List<Car> active) {
        FreeSpaceAccess.verifyRecordedUnload(2, 0, target, FreeSpaceAccess.Gate.defaultGate(),
                active, List.of(new Point(0, target.z()), new Point(0, 2000), new Point(0, -2000)));
    }

    @Test void blockedCarCannotUnloadUntilTheCarInFrontHasLeft() {
        var front = car(1, 7000);
        var rear = car(2, 12000);
        assertThrows(IllegalArgumentException.class, () -> verify(rear, List.of(front, rear)));
        assertDoesNotThrow(() -> verify(front, List.of(front, rear)));
        assertDoesNotThrow(() -> verify(rear, List.of(rear)));
    }

    @Test void targetMustBePresentInTheCurrentOccupancy() {
        var target = car(1, 7000);
        assertThrows(IllegalArgumentException.class, () -> verify(target, List.of()));
    }

    @Test void historicalStopReplaysAgainstRemainingVehicles() throws Exception {
        assertEquals("GEOMETRIC_MONOTONE_V722/STERN_40/17a150bb3bf64f444057a1573d7bd9ddef27eaefcfddffd8c29a2ad2d4a4ac57",
                FreeSpaceAccess.POLICY);
        try (var stream = getClass().getResourceAsStream("/stowage/unload-plan27-stop622.json")) {
            assertNotNull(stream);
            var fixture = new ObjectMapper().readTree(stream);
            var live = new HashMap<Long, Car>();
            var order = new HashMap<Long, Integer>();
            var events = new HashMap<Long, com.fasterxml.jackson.databind.JsonNode>();
            for (var row : fixture.path("cars")) {
                long id = row.path("id").asLong();
                // Only footprint geometry is used by the path verifier.
                var spec = new StowageEngine.Vehicle(id, VehicleType.MEDIUM, PriorityType.GENERAL,
                        row.path("l").asInt(), row.path("w").asInt(), row.path("h").asInt(),
                        row.path("kg").asDouble(), 1, 2);
                live.put(id, new Car(spec, row.path("x").asDouble() - 6400, row.path("z").asDouble(), -1, List.of()));
                order.put(id, row.path("order").asInt());
            }
            for (var event : fixture.path("events")) events.put(event.path("id").asLong(), event);
            java.util.function.BiConsumer<Long, Map<Long, Car>> verify = (id, occupied) -> {
                var event = events.get(id);
                var gate = new FreeSpaceAccess.Gate(event.path("gateMin").asDouble() - 6400,
                        event.path("gateMax").asDouble() - 6400, 0);
                var points = new ArrayList<Point>();
                for (var p : event.path("points")) points.add(new Point(p.path("xMm").asDouble() - 6400, p.path("yMm").asDouble()));
                FreeSpaceAccess.verifyRecordedUnload(2, event.path("sequence").asInt(), occupied.get(id), gate, occupied.values(), points);
            };
            assertThrows(IllegalArgumentException.class, () -> verify.accept(1861L, live));
            var proofOrderLive = new HashMap<>(live);
            var proofOrder = events.keySet().stream()
                    .sorted(Comparator.comparingInt(id -> events.get(id).path("sequence").asInt())).toList();
            for (long id : proofOrder) {
                assertDoesNotThrow(() -> verify.accept(id, proofOrderLive), "proof order " + id);
                proofOrderLive.remove(id);
            }
            var due = events.keySet().stream().sorted(Comparator.comparingInt(order::get)).toList();
            for (long id : due) {
                assertDoesNotThrow(() -> verify.accept(id, live), "unload " + id);
                live.remove(id);
            }
            assertEquals(16, live.size());
        }
    }
}
