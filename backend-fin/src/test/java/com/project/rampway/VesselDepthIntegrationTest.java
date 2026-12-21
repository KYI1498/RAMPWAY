package com.project.rampway;

import com.project.rampway.vessels.admin.service.AdminVesselService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

// 기존 선박 행의 깊이만 임시 수정하고 테스트 종료 시 롤백한다.
@SpringBootTest
@Import(EquipmentPlateIntegrationTest.NoBackgroundTasks.class)
@Transactional
@EnabledIfEnvironmentVariable(named = "RAMPWAY_DEPTH_DB_TEST", matches = "true")
class VesselDepthIntegrationTest {
    @Autowired AdminVesselService vessels;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;

    @Test
    void persistsDepthAndPreservesOmittedField() {
        Long id = jdbc.queryForObject("select id from public.vessels where vessel_code='DB01'", Long.class);
        vessels.write(id, json.readTree("{\"depthMm\":3000}"));
        entities.flush();
        entities.clear();
        assertEquals(3000, vessels.detail(id).path("depthMm").asInt());
        vessels.write(id, json.readTree("{\"description\":null}"));
        entities.flush();
        entities.clear();
        assertEquals(3000, jdbc.queryForObject("select depth_mm from public.vessels where id=?", Integer.class, id));
        vessels.write(id, json.readTree("{\"depthMm\":null}"));
        entities.flush();
        entities.clear();
        assertTrue(vessels.detail(id).path("depthMm").isNull());
    }
}
