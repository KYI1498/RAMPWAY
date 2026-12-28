package com.project.rampway.stowage.v74;

import com.project.rampway.placement.admin.service.PlacementInputService;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import com.project.rampway.voyages.service.TimetableService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.junit.jupiter.api.Assertions.*;

// 실제 시연 항차를 읽기 전용으로 검증한다. 배치안은 DB에 저장하지 않는다.
@EnabledIfEnvironmentVariable(named = "RAMPWAY_DEMO_INPUT_READ_ONLY", matches = "true")
@SpringBootTest(classes = DemoPlacementInputReadOnlyTest.Config.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.sql.init.mode=never"})
@ActiveProfiles("demo-input-readonly")
@Transactional(readOnly = true)
class Estr261PlacementReadOnlyTest {
    @Autowired PlacementInputService inputs;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired VoyageRepository voyages;
    @Autowired VehicleRepository vehiclesRepository;
    @Autowired NamedParameterJdbcTemplate namedJdbc;

    @Test void recommendsAndValidatesFirstStopWithDatabaseModelContracts() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        var date = java.time.LocalDate.of(2026, 12, 30);
        assertTrue(voyages.findById(261L).orElseThrow().isCustomerHidden());
        assertTrue(voyages.searchRoute(date, 1L, 2L, PageRequest.of(0, 100))
                .stream().noneMatch(v -> v.getId() == 261L));
        assertTrue(voyages.findStatusBoard(date, null, PageRequest.of(0, 100))
                .stream().noneMatch(v -> v.getId() == 261L));
        assertTrue(new TimetableService(namedJdbc, new com.project.rampway.voyages.service.CustomerVoyageVisibility()).list(date, 1L, 2L, 0).content()
                .stream().noneMatch(v -> v.timetableId() == 261L));
        assertEquals(26, jdbc.queryForObject("""
                select count(*) from reservations where voyage_id = 261
                and fare_snapshot ? 'passengers' and fare_snapshot ? 'totalAmount'
                and fare_snapshot->'vehicle' ? 'fareId'
                """, Integer.class));
        for (long stop : new long[]{1281, 1282, 1283}) {
            assertTrue(inputs.findAssignedStop(9, stop, false).orElseThrow().writable());
        }
        var input = json.createObjectNode().put("voyageId", 261).put("voyageStopId", 1281)
                .put("vesselId", 3).put("currentStopOrder", 1).put("executionMode", "FINAL");
        input.set("vessel", inputs.findVessel(3));
        var decks = input.putArray("decks");
        inputs.findActiveDecks(3).forEach(decks::add);
        var route = input.putArray("route");
        inputs.findRoute(261).forEach(route::add);
        var manifest = json.createArrayNode();
        inputs.findVehicles(261, 1).forEach(manifest::add);
        inputs.attachVirtualContract(decks, manifest);
        input.set("fullManifest", manifest.deepCopy());
        var vehicles = input.putArray("vehicles");
        for (var vehicle : manifest) {
            if (vehicle.path("boardingStopOrder").asInt() == 1
                    && "CHECKED_IN".equals(vehicle.path("status").asString())) vehicles.add(vehicle);
        }
        assertEquals(24, vehicles.size());
        assertEquals("LARGE", decks.get(0).path("layoutData").path("v74").path("vehicleTypes").path("1").asString());
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        var result = adapter.request("recommend", input);
        var placements = result.path("candidates").get(0).path("placements");
        assertEquals(24, placements.size());
        var validation = input.deepCopy();
        var rows = validation.putObject("plan").putArray("placements");
        for (var placement : placements) {
            var row = placement.deepCopy();
            if (row instanceof ObjectNode object && !object.has("vesselDeckId")) {
                object.set("vesselDeckId", placement.path("deckId"));
            }
            rows.add(row);
        }
        var verdict = adapter.request("validate", validation);
        assertTrue(verdict.path("valid").asBoolean(), verdict.toString());
        // 물리 램프가 검증되지 않았으므로 실운항 승인 완료로 간주하지 않는다.
        assertEquals("UNVERIFIED", verdict.path("physicalRampStatus").asString());
        assertFalse(verdict.path("animationEligible").asBoolean());
    }

    @Test void existingVesselOneDailyVoyageStillAcceptsItsDatabaseContract() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        assertEquals(1L, voyages.findById(124L).orElseThrow().getVesselId());
        var input = json.createObjectNode().put("voyageId", 124).put("vesselId", 1)
                .put("currentStopOrder", 1).put("executionMode", "VIRTUAL");
        input.set("vessel", inputs.findVessel(1));
        var decks = input.putArray("decks");
        inputs.findActiveDecks(1).forEach(decks::add);
        var route = input.putArray("route");
        inputs.findRoute(124).forEach(route::add);
        var vehicles = input.putArray("vehicles");
        inputs.findVehicles(124, 0).forEach(vehicles::add);
        assertFalse(vehicles.isEmpty());
        inputs.attachVirtualContract(decks, vehicles);
        input.set("fullManifest", vehicles.deepCopy());
        var adapter = new V74PlacementAdapter(json, new StowageEngineService(json));
        assertDoesNotThrow(() -> adapter.engineInputForReplay(input));
    }

    @Test void seededWhitelistVehiclesMatchTheirModelsAndAreNotPublicInProduction() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        var rows = jdbc.queryForList("""
                select plate_number, vehicle_model_id from vehicles
                where whitelist_organization = 'RAMPWAY S40 DEMO 20261230' order by plate_number
                """);
        assertEquals(4, rows.size());
        for (var row : rows) {
            String plate = (String) row.get("plate_number");
            Long model = ((Number) row.get("vehicle_model_id")).longValue();
            assertTrue(vehiclesRepository.findPublicWhitelistModelIds(plate, false).isEmpty());
            assertTrue(vehiclesRepository.findPublicWhitelistModelIds(plate, true).contains(model));
            assertFalse(vehiclesRepository.findQualifiedWhitelistIds(model, plate,
                    java.time.LocalDate.of(2026, 12, 30), null, true, 261L).isEmpty());
            assertTrue(vehiclesRepository.findQualifiedWhitelistIds(model, plate,
                    java.time.LocalDate.of(2026, 12, 30), null, false, 261L).isEmpty());
            assertTrue(vehiclesRepository.findQualifiedWhitelistIds(model, plate,
                    java.time.LocalDate.of(2026, 12, 30), null, true, 124L).isEmpty());
        }
        assertTrue(voyages.searchRoute(java.time.LocalDate.of(2026, 12, 30), 1L, 2L,
                PageRequest.of(0, 100)).stream().noneMatch(v -> v.getId() == 261L));
    }

    @Test void adminModesSeparateSeedAndOperationalVessel() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        var demo = com.project.rampway.voyages.service.DemoVoyageGuard.adminMode("DEMO");
        var operational = com.project.rampway.voyages.service.DemoVoyageGuard.adminMode("OPERATIONAL");
        org.springframework.data.jpa.domain.Specification<com.project.rampway.voyages.entity.Voyage> seed =
                (v, q, cb) -> cb.equal(v.get("id"), 261L);
        org.springframework.data.jpa.domain.Specification<com.project.rampway.voyages.entity.Voyage> vesselOne =
                (v, q, cb) -> cb.equal(v.get("vesselId"), 1L);
        assertEquals(1, voyages.count(demo.and(seed)));
        assertEquals(0, voyages.count(operational.and(seed)));
        assertEquals(0, voyages.count(demo.and(vesselOne)));
    }
}
