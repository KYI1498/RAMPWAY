package com.project.rampway.stowage.v74;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.admin.service.PlacementInputService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RAMPWAY_DEMO_INPUT_READ_ONLY", matches="true")
@SpringBootTest(classes=DemoPlacementInputReadOnlyTest.Config.class, webEnvironment=SpringBootTest.WebEnvironment.NONE,
        properties={"spring.jpa.hibernate.ddl-auto=validate", "spring.sql.init.mode=never"})
@ActiveProfiles("demo-input-readonly")
@Transactional(readOnly=true)
class DemoPlacementInputReadOnlyTest {
    @Configuration
    @Profile("demo-input-readonly")
    @EnableAutoConfiguration
    @EntityScan("com.project.rampway")
    @EnableJpaRepositories("com.project.rampway")
    @Import({PlacementInputService.class, JpaJson.class})
    static class Config {}

    @Autowired PlacementInputService inputs;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test void buildsAndValidatesTheActualDemoInputWithoutSaving() {
        jdbc.execute("SET TRANSACTION READ ONLY");
        assertTrue(inputs.findRoute(1252).stream().anyMatch(row -> row.path("id").asLong() == 6243));
        var decks = json.createArrayNode();
        inputs.findActiveDecks(1).forEach(decks::add);
        var vehicles = json.createArrayNode();
        inputs.findVehicles(1252, 1).forEach(vehicles::add);
        inputs.attachVirtualContract(decks, vehicles);
        assertEquals(34, vehicles.size());
        var types = decks.get(0).path("layoutData").path("v74").path("vehicleTypes");
        assertEquals("SMALL", types.path("14").asString());
        assertEquals("MEDIUM", types.path("15").asString());
        assertEquals("BUS", types.path("5").asString());
        assertEquals("MEDIUM", types.path("1").asString());
        assertEquals("TRUCK_5T", types.path("2").asString());
        assertEquals("TRUCK_1T", types.path("3").asString());
        var input = json.createObjectNode();
        input.set("vessel", inputs.findVessel(1));
        input.set("decks", decks);
        input.set("vehicles", vehicles);
        input.put("executionMode", "FINAL").put("currentStopOrder", 1);
        var route = json.createArrayNode();
        inputs.findRoute(1252).forEach(route::add);
        input.set("route", route);
        input.set("fullManifest", vehicles.deepCopy());
        var engine = new StowageEngineService(json);
        var adapter = new V74PlacementAdapter(json, engine);
        assertDoesNotThrow(() -> adapter.verifyNativeCentered(input));
        var normalized = (tools.jackson.databind.JsonNode) org.springframework.test.util.ReflectionTestUtils
                .invokeMethod(adapter, "normalizeForEngine", input);
        assertNotNull(normalized);
        Object context = org.springframework.test.util.ReflectionTestUtils.invokeMethod(engine, "prepare", normalized);
        assertNotNull(context);
        assertNotNull(org.springframework.test.util.ReflectionTestUtils.invokeMethod(engine, "prepare", normalized));
    }
}
