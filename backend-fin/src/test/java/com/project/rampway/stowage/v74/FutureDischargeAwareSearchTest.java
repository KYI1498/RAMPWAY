package com.project.rampway.stowage.v74;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.Comparator;
import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class FutureDischargeAwareSearchTest {
    @Test
    void laterBoardersMustPreserveEarlierVehiclesFutureUnloadRoutes() throws Exception {
        var json = new ObjectMapper();
        try (InputStream source = getClass().getResourceAsStream("/placement-1259-6266-mixed30.json")) {
            assertNotNull(source);
            var input = json.readTree(source).path("input");
            var context = new StowageEngineService(json).prepare(
                    new V74PlacementAdapter(json, new StowageEngineService(json)).engineInputForReplay(input));
            var byId = context.vehicles().stream().collect(java.util.stream.Collectors.toMap(
                    StowageEngine.Vehicle::id, vehicle -> vehicle));
            // The JSON uses 1-based stopOrder; the engine internally normalizes it to 0-based indexes.
            assertEquals(1, byId.get(12095L).board());
            assertEquals(1, byId.get(12096L).board());
            assertEquals(2, byId.get(12074L).exit());
            assertEquals(2, byId.get(12077L).exit());

            long started = System.nanoTime();
            var result = MaxRectsVoyageSearch.search(context.fixture(), context.grid(), context.vehicles());
            long elapsedMs = (System.nanoTime() - started) / 1_000_000;
            assertNotNull(result.schedule(), "Expected a complete layout accepted by independent full-voyage replay");
            assertNotNull(result.proof());
            assertEquals(34, ZonePlan.bookings(result.schedule()).size());
            assertEquals("VALID_PLAN", result.proof().status());
            FreeSpaceVoyage.verifyReplay(context.fixture(), result.schedule(), result.proof());

            var afterSecondBoardFrame = result.schedule().frames().get(1);
            var beforeSecondBoard = afterSecondBoardFrame.cars().stream().filter(c -> c.v().board() < 1).toList();
            assertTrue(beforeSecondBoard.stream().anyMatch(c -> c.v().id() == 12074L));
            assertTrue(beforeSecondBoard.stream().anyMatch(c -> c.v().id() == 12077L));
            assertTrue(beforeSecondBoard.stream().noneMatch(c -> c.v().id() == 12095L || c.v().id() == 12096L));
            assertTrue(afterSecondBoardFrame.cars().stream().anyMatch(c -> c.v().id() == 12095L));
            assertTrue(afterSecondBoardFrame.cars().stream().anyMatch(c -> c.v().id() == 12096L));

            var gate = FreeSpaceAccess.Gate.defaultGate();
            var beforeLive = beforeSecondBoard.stream().filter(c -> c.v().exit() >= 2).toList();
            var afterLive = afterSecondBoardFrame.cars().stream().filter(c -> c.v().exit() >= 2).toList();
            var beforeFutureUnload = FreeSpaceVoyage.planUnload(2, beforeLive, gate, true, 500, 1500, 30000);
            var afterFutureUnload = FreeSpaceVoyage.planUnload(2, afterLive, gate, true, 500, 1500, 30000);
            assertEquals("VALID_ORDER", beforeFutureUnload.status(), "Earlier-only occupancy must retain both future exits");
            assertEquals("VALID_ORDER", afterFutureUnload.status(), "Full replay must preserve the same exits after later boarders arrive");

            var expected = new HashSet<Long>();
            context.vehicles().forEach(v -> expected.add(v.id()));
            assertEquals(34, expected.size());
            long loads = result.proof().events().stream().filter(FreeSpaceAccess.Proof::entering).count();
            long unloads = result.proof().events().stream().filter(event -> !event.entering()).count();
            assertEquals(34, loads);
            assertEquals(34, unloads);

            System.out.printf("FUTURE_ACCESS_SEARCH variants=%d expanded=%d checked=%d elapsedMs=%d replayEvents=%d loads=%d unloads=%d phase=%s%n",
                    result.variants(), result.expanded(), result.checked(), elapsedMs, result.proof().events().size(), loads, unloads,
                    result.failure());
            System.out.printf("FUTURE_ACCESS_STOP stopOrder=2 beforeCount=%d afterCount=%d laterBoardersPresentAfter=true; "
                            + "futureUnloadStopOrder=3 before=%s after=%s%n", beforeLive.size(), afterLive.size(),
                    beforeFutureUnload.status(), afterFutureUnload.status());
            for (var route : java.util.List.of(beforeFutureUnload, afterFutureUnload)) {
                for (var event : route.events().stream().filter(p -> p.vehicle().v().id() == 12074L
                        || p.vehicle().v().id() == 12077L).toList()) {
                    System.out.printf("FUTURE_ACCESS_PATH phase=%s stopOrder=%d id=%d waypoints=%s%n",
                            route == beforeFutureUnload ? "beforeLaterBoarders" : "afterLaterBoarders",
                            event.stop() + 1, event.vehicle().v().id(), event.waypoints());
                }
            }
            for (var stage : java.util.List.of(beforeLive, afterLive)) {
                String phase = stage == beforeLive ? "beforeLaterBoarders" : "afterLaterBoarders";
                stage.stream().sorted(Comparator.comparingLong((ZonePlan.Car c) -> c.v().id())).forEach(c ->
                        System.out.printf("FUTURE_ACCESS_POSE phase=%s stopOrder=2 id=%d x=%.1f z=%.1f length=%d width=%d height=%d boardOrder=%d exitOrder=%d%n",
                                phase, c.v().id(), c.x(), c.z(), c.v().length(), c.v().width(), c.v().height(),
                                c.v().board() + 1, c.v().exit() + 1));
            }
        }
    }
}
