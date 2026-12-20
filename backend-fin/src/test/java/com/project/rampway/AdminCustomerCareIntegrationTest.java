package com.project.rampway;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.dashboard.admin.service.AdminReportService;
import com.project.rampway.members.admin.service.AdminCustomerCareService;
import com.project.rampway.members.service.ResidentEvidenceService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import static org.junit.jupiter.api.Assertions.*;

// 실제 DB의 기존 행을 임시로 사용하며 감사 기록을 포함한 변경은 모두 롤백한다.
@SpringBootTest
@Import(EquipmentPlateIntegrationTest.NoBackgroundTasks.class)
@Transactional
@EnabledIfEnvironmentVariable(named = "RAMPWAY_EQUIPMENT_DB", matches = "true")
class AdminCustomerCareIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired AdminReportService reports;

    @Test
    void reportQueriesAndAccess() {
        var admins=jdbc.queryForList("select id from members where role='SUPER_ADMIN' and status='ACTIVE' and deleted_at is null limit 1",Long.class);
        var users=jdbc.queryForList("select id from members where role='USER' and status='ACTIVE' and deleted_at is null limit 1",Long.class);
        org.junit.jupiter.api.Assumptions.assumeFalse(admins.isEmpty() || users.isEmpty());
        var from=java.time.LocalDate.of(2026,1,1);
        var to=from.plusDays(364);
        for (var kind:AdminReportService.Kind.values()) {
            var first=reports.report(admins.getFirst(),kind,from,to,null,null,0,10);
            var next=reports.report(admins.getFirst(),kind,from,to,null,null,1,10);
            assertEquals(first.totalElements(),next.totalElements());
            assertTrue(first.content().size()<=10);
            assertThrows(AdminRequestException.class,()->reports.report(users.getFirst(),kind,from,to,null,null,0,10));
        }
        assertThrows(AdminRequestException.class,()->reports.report(admins.getFirst(),
                AdminReportService.Kind.SALES,to,from,null,null,0,10));
    }

    @Test
    void editsAnswerAndReadsEncryptedEvidenceWithScope() throws Exception {
        var admins = jdbc.queryForList("select id from members where role='SUPER_ADMIN' and status='ACTIVE' and deleted_at is null limit 1", Long.class);
        var users = jdbc.queryForList("select id from members where role='USER' and status='ACTIVE' and deleted_at is null limit 1", Long.class);
        org.junit.jupiter.api.Assumptions.assumeFalse(admins.isEmpty() || users.isEmpty());
        long actor=admins.getFirst(), member=users.getFirst();
        UUID inquiry=UUID.randomUUID(), application=UUID.randomUUID();
        byte[] key=new byte[32], nonce=new byte[12], document="%PDF-test".getBytes(StandardCharsets.UTF_8);
        new java.security.SecureRandom().nextBytes(key);
        new java.security.SecureRandom().nextBytes(nonce);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        cipher.updateAAD((member+":"+application).getBytes(StandardCharsets.UTF_8));
        byte[] body=cipher.doFinal(document);
        byte[] encrypted=ByteBuffer.allocate(nonce.length+body.length).put(nonce).put(body).array();
        jdbc.update("""
            update members set inquiries=?::jsonb, island_resident_application=?::jsonb,
            island_resident_evidence=? where id=?
            """, """
            [{"id":"%s","status":"ANSWERED","answer":{"content":"before","createdAt":"2026-01-01T00:00:00Z"}}]
            """.formatted(inquiry), """
            {"applicationId":"%s","portId":1,"status":"PENDING","submittedAt":"2026-01-01T00:00:00Z","evidenceContentType":"application/pdf"}
            """.formatted(application), encrypted, member);
        var evidence=new ResidentEvidenceService(jdbc,Base64.getEncoder().encodeToString(key));
        var care=new AdminCustomerCareService(jdbc,json,evidence);
        assertThrows(AdminRequestException.class,()->care.editAnswer(member,inquiry,"denied"));
        assertThrows(AdminRequestException.class,()->care.evidence(member,application));
        var updated=care.editAnswer(actor,inquiry,"after");
        assertEquals("after",updated.path("answer").path("content").asText());
        assertEquals("2026-01-01T00:00:00Z",updated.path("answer").path("createdAt").asText());
        assertArrayEquals(document,care.evidence(actor,application).content());
        assertEquals(1,jdbc.queryForObject("""
            select jsonb_array_length(inquiries->0->'answerHistory') from members where id=?
            """,Integer.class,member));
        assertEquals(1,jdbc.queryForObject("""
            select jsonb_array_length(island_resident_application->'evidenceAccessHistory') from members where id=?
            """,Integer.class,member));
    }
}
