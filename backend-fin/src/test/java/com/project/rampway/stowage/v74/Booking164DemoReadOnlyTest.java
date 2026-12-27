package com.project.rampway.stowage.v74;

import com.project.rampway.placement.admin.service.PlacementInputService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

// 지정된 로컬 항차의 가상 배치만 읽기 전용으로 재현한다.
@EnabledIfEnvironmentVariable(named = "RAMPWAY_DEMO_INPUT_READ_ONLY", matches = "true")
@SpringBootTest(classes = DemoPlacementInputReadOnlyTest.Config.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {"spring.jpa.hibernate.ddl-auto=validate", "spring.sql.init.mode=never"})
@ActiveProfiles("demo-input-readonly")
@Transactional(readOnly = true)
class Booking164DemoReadOnlyTest {
    @Autowired PlacementInputService inputs;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test void generatesVirtualPositionsWithoutWriting() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        Long vessel = jdbc.queryForObject("SELECT vessel_id FROM voyages WHERE id = 164", Long.class);
        var input = json.createObjectNode().put("voyageId", 164).put("voyageStopId", 688)
                .put("vesselId", vessel).put("currentStopOrder", 1).put("executionMode", "VIRTUAL");
        input.set("vessel", inputs.findVessel(vessel));
        var decks = input.putArray("decks");
        inputs.findActiveDecks(vessel).forEach(decks::add);
        var route = input.putArray("route");
        inputs.findRoute(164).forEach(route::add);
        var vehicles = input.putArray("vehicles");
        inputs.findVehicles(164, 0).forEach(vehicles::add);
        input.set("fullManifest", vehicles.deepCopy());
        inputs.attachVirtualContract(decks, vehicles);
        var result = new V74PlacementAdapter(json, new StowageEngineService(json)).request("recommend", input);
        assertFalse(result.path("candidates").isEmpty());
        assertEquals(vehicles.size(), result.path("candidates").get(0).path("placements").size());
    }
}
