package com.project.rampway.placement.admin.service;

import com.project.rampway.stowage.v74.StowageEngineService;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.service.DemoVoyageGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import java.sql.DriverManager;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RAMPWAY_READ_ONLY_DEMO_DIAGNOSTIC", matches = "1")
class LiveDemoValidationReadOnlyTest {
    @Test void inspectSavedDemoPlan() throws Exception {
        var json = new ObjectMapper();
        try (var connection = DriverManager.getConnection(System.getenv("DB_URL"),
                System.getenv("DB_USERNAME"), System.getenv("DB_PASSWORD"))) {
            connection.setReadOnly(true);
            connection.setAutoCommit(false);
            try (var statement = connection.createStatement()) {
                statement.execute("SET TRANSACTION READ ONLY");
                try (var rs = statement.executeQuery("""
                    SELECT p.input_snapshot::text, p.execution_mode, v.vessel_id,
                           v.voyage_number, v.status_reason,
                           (SELECT coalesce(jsonb_agg(jsonb_build_object(
                              'reservationVehicleId', x.reservation_vehicle_id,
                              'vesselDeckId', x.vessel_deck_id, 'xMm', x.x_mm, 'yMm', x.y_mm,
                              'rotationDeg', x.rotation_deg, 'loadingOrder', x.loading_order,
                              'unloadingOrder', x.unloading_order)), '[]'::jsonb)::text
                            FROM vehicle_placements x WHERE x.placement_plan_id=p.id)
                    FROM placement_plans p JOIN voyages v ON v.id=p.voyage_id
                    WHERE p.id=1 AND p.voyage_id=125 AND p.voyage_stop_id=621
                    """)) {
                    assertTrue(rs.next(), "Target plan not found");
                    var input = (ObjectNode) json.readTree(rs.getString(1));
                    input.put("executionMode", rs.getString(2));
                    input.putObject("plan").set("placements", json.readTree(rs.getString(6)));
                    var voyage = new Voyage();
                    voyage.setVesselId(rs.getLong(3));
                    voyage.setVoyageNumber(rs.getString(4));
                    voyage.setStatusReason(rs.getString(5));
                    boolean demo = DemoVoyageGuard.isDemoVoyage(voyage);
                    System.out.printf("DEMO_MARKERS vessel3=%s numberMatch=%s reasonMatch=%s adminTest=%s guardLocation=%s%n",
                        Long.valueOf(3).equals(voyage.getVesselId()),
                        "RW-DEMO24-20261230-0750".equals(voyage.getVoyageNumber()),
                        "RW-DEMO24-20261230".equals(voyage.getStatusReason()), voyage.isAdminTestVoyage(),
                        DemoVoyageGuard.class.getProtectionDomain().getCodeSource().getLocation());
                    boolean deck = PlacementValidationPolicy.isDemoVirtualDeck(input);
                    var result = new StowageEngineService(json).request("validate", input);
                    System.out.printf("READ_ONLY_DEMO demo=%s deck=%s vehicles=%d placements=%d valid=%s reason=%s virtual=%s physical=%s scope=%s proofScope=%s playback=%s eligible=%s%n",
                        demo, deck, input.path("vehicles").size(), input.path("plan").path("placements").size(),
                        result.path("valid").asBoolean(false), result.path("reason").asString("NONE"),
                        result.path("virtualPathStatus").asString("NONE"), result.path("physicalRampStatus").asString("NONE"),
                        result.path("validationScope").asString("NONE"), result.path("routeProof").path("proofScope").asString("NONE"),
                        result.path("routeProof").path("virtualPlaybackEligible").asBoolean(false),
                        PlacementValidationPolicy.canApproveDemo(demo && deck, input, result));
                    assertTrue(demo, "Target must match the stored demo markers");
                    assertTrue(deck, "Target must use the virtual STERN_40 deck");
                    assertTrue(result.path("valid").asBoolean(false), "Saved coordinates must pass virtual validation");
                    assertEquals("UNVERIFIED", result.path("physicalRampStatus").asString());
                    assertTrue(PlacementValidationPolicy.canApproveDemo(demo && deck, input, result),
                            "Verified demo path must be eligible without physical certification");
                }
            } finally { connection.rollback(); }
        }
    }
}
