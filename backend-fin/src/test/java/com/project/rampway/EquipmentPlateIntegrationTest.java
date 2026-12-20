package com.project.rampway;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.service.PlateLogService;
import com.project.rampway.plates.admin.service.AiPlateImportService;
import com.project.rampway.plates.admin.dto.AiPlateImport;
import com.project.rampway.plates.admin.service.PlateRecognitionService;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.ports.admin.service.AdminPortService;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.vessels.admin.service.AdminVesselService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 PostgreSQL 스키마에서만 실행하며 모든 변경은 테스트 종료 시 롤백한다.
@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "RAMPWAY_EQUIPMENT_DB", matches = "true")
class EquipmentPlateIntegrationTest {
    @TestConfiguration
    static class NoBackgroundTasks {
        // 검증 중 예약·결제 관련 스케줄러가 실행되지 않도록 한다.
        @Bean(name = "taskScheduler")
        TaskScheduler scheduler() {
            return mock(TaskScheduler.class);
        }
    }

    @Autowired AdminPortService ports;
    @Autowired AdminVesselService vessels;
    @Autowired PlateLogRepository plateLogs;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext web;
    @Autowired PlacementService placement;

    @Test
    void equipmentConfigRoundTripAndInvalidValues() throws Exception {
        long port = jdbc.queryForObject("select min(id) from ports", Long.class);
        long vessel = jdbc.queryForObject("select min(id) from vessels", Long.class);
        var input = json.readTree("{\"equipmentConfig\":{\"cameras\":[{\"id\":\"test\"}]}}");
        ports.write(port, input);
        vessels.write(vessel, input);
        entities.flush();
        entities.clear();
        assertEquals("test", ports.detail(port).path("equipmentConfig").path("cameras").get(0).path("id").asText());
        assertEquals("test", vessels.detail(vessel).path("equipmentConfig").path("cameras").get(0).path("id").asText());
        for (String value : List.of("null", "[]", "\"text\"")) {
            var invalid = json.readTree("{\"equipmentConfig\":" + value + "}");
            assertThrows(RuntimeException.class, () -> ports.write(port, invalid));
            assertThrows(RuntimeException.class, () -> vessels.write(vessel, invalid));
        }
    }

    @Test
    void storesCameraAndReturnsCrop() {
        // 기존 로그를 임시로 사용하며 권한 서비스는 이 저장 검증에서만 대체한다.
        var id = jdbc.queryForObject("select min(id) from plate_logs", Long.class);
        var log = plateLogs.findById(id).orElseThrow();
        String session = java.util.UUID.randomUUID().toString();
        log.setRecognitionSessionId(session);
        log.setCameraId(null);
        log.setCameraCode(null);
        log.setPlateCrop(null);
        entities.flush();
        var scopes = mock(AdminScopeService.class);
        var recognition = mock(PlateRecognitionService.class);
        long stop = log.getVoyageStopId();
        when(recognition.stop(id)).thenReturn(stop);
        when(recognition.detail(id)).thenReturn(new HashMap<>());
        when(recognition.candidates(id)).thenReturn(Map.of("vehicles", List.of()));
        var service = new PlateLogService(scopes, recognition, plateLogs);
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        service.attachCrop(1, stop, session, "1", jpeg);
        entities.flush();
        entities.clear();
        var saved = plateLogs.findById(id).orElseThrow();
        assertEquals("1", saved.getCameraId());
        assertEquals("1", saved.getCameraCode());
        assertEquals("image/jpeg", saved.getPlateCropContentType());
        assertArrayEquals(jpeg, service.crop(1, id).bytes());
        verify(scopes).requireStop(1, stop, true);
        verify(scopes, atLeastOnce()).requireStop(1, stop, false);
    }

    @Test
    void unauthenticatedImportAndCropAreDenied() throws Exception {
        var security = web.getBean("springSecurityFilterChain", Filter.class);
        var mvc = MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
        mvc.perform(post("/api/admin/plate-logs/ai-import")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/plate-logs/1/crop")).andExpect(status().isUnauthorized());
    }

    @Test
    void readsAssignedVesselSceneFromDatabase() {
        // 실제 선박 관리자 배정과 항차를 찾아 3D 화면의 서버 응답을 검증한다.
        var assignments = jdbc.queryForList("""
                select a.member_id, s.id as stop_id, v.vessel_id
                from vessel_assignments a
                join members m on m.id = a.member_id
                join voyages v on v.vessel_id = a.vessel_id
                join voyage_stops s on s.voyage_id = v.id
                where a.ended_at is null and m.status = 'ACTIVE' and m.role = 'VESSEL_MANAGER'
                limit 1
                """);
        org.junit.jupiter.api.Assumptions.assumeFalse(assignments.isEmpty(), "활성 선박 관리자 배정이 없습니다.");
        var row = assignments.getFirst();
        var scene = placement.scene(((Number) row.get("member_id")).longValue(),
                ((Number) row.get("stop_id")).longValue(), null);
        assertEquals(((Number) row.get("vessel_id")).longValue(), scene.path("vesselId").asLong());
        assertTrue(scene.path("vessel").isObject());
        assertTrue(scene.path("decks").isArray());
        assertTrue(scene.path("vehicles").isArray());
    }

    @Test
    void decodesAiCameraResult() throws Exception {
        // 외부 AI 대신 로컬 응답을 사용하여 카메라 식별자와 JPEG 전달을 확인한다.
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        String session = java.util.UUID.randomUUID().toString();
        String body = """
                {"cameraId":"1","results":[{"sessionId":"%s","status":"confirmed",
                "plate":"12가3456","plateCropContentType":"image/jpeg","plateCropBase64":"%s"}]}
                """.formatted(session, java.util.Base64.getEncoder().encodeToString(jpeg));
        server.createContext("/api/cameras/1/results", exchange -> {
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        try {
            var scopes = mock(AdminScopeService.class);
            var logs = mock(PlateLogService.class);
            when(logs.attachCrop(eq(1L), eq(2L), eq(session), eq("1"), any())).thenReturn(Map.of("id", 3));
            var importer = new AiPlateImportService("http://127.0.0.1:" + server.getAddress().getPort(),
                    "1", scopes, logs, json);
            assertEquals(3, importer.importResult(1, new AiPlateImport(2L, "ENTRY", session)).get("id"));
            verify(logs).receive(eq(1L), argThat(input -> "SUCCESS".equals(input.status())));
            verify(logs).attachCrop(eq(1L), eq(2L), eq(session), eq("1"), aryEq(jpeg));
        } finally {
            server.stop(0);
        }
    }
}
