package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberDtos;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

// 실제 PostgreSQL에서 회원 변경과 소셜 가입의 영속 상태를 확인한다.
@SpringBootTest(properties = {
        "rampway.legal.terms-version=test-terms",
        "rampway.legal.privacy-version=test-privacy"
})
@EnabledIfEnvironmentVariable(named = "RAMPWAY_CONTRACT_DB", matches = "true")
@RecordApplicationEvents
@Transactional
class MemberEmailChangePersistenceTest {
    @Autowired MemberEmailChanges changes;
    @Autowired MemberSessions sessions;
    @Autowired JdbcTemplate jdbc;
    @Autowired EntityManager entities;
    @Autowired PasswordEncoder passwords;
    @Autowired ApplicationEvents events;

    @Test
    void changesOnlyAfterOwnCodeIsConfirmedAndConsumesCodeOnce() {
        // 실제 SMTP 대신 커밋 후 발송에 쓰이는 이벤트를 확인한다.
        Long owner = member("email-owner");
        Long other = member("email-other");
        var issued = changes.start(owner, new MemberDtos.EmailChange("NEW@example.test", "FixturePassword!"));
        assertEquals("email-owner@example.test", email(owner));
        var mail = events.stream(AuthMail.class).findFirst().orElseThrow();
        assertEquals("new@example.test", mail.email());
        String code = mail.body().replaceFirst("^.*?([0-9]{6}).*$", "$1");
        var request = new AuthDtos.Verify(issued.challengeId(), code);
        assertThrows(ApiException.class, () -> changes.confirm(other, request));
        String wrong = code.equals("000000") ? "111111" : "000000";
        assertThrows(ApiException.class, () -> changes.confirm(owner, new AuthDtos.Verify(issued.challengeId(), wrong)));
        entities.flush();
        assertEquals(1, jdbc.queryForObject("select failed_attempts from guest_email_challenges where id = ?",
                Integer.class, issued.challengeId()));
        assertEquals("email-owner@example.test", email(owner));

        var result = changes.confirm(owner, request);
        entities.flush();
        assertEquals("new@example.test", email(owner));
        assertNotNull(result.emailVerifiedAt());
        assertThrows(ApiException.class, () -> changes.confirm(owner, request));
    }

    @Test
    void blocksLinkedSocialAccountsAndStaleConsentVersions() {
        Long owner = member("email-social");
        jdbc.update("update members set kakao_subject = ? where id = ?", "social-fixture", owner);
        assertEquals("SOCIAL_EMAIL_CHANGE_FORBIDDEN", assertThrows(ApiException.class,
                () -> changes.start(owner, new MemberDtos.EmailChange("new@example.test", "FixturePassword!"))).getCode());

        var stale = List.of(new MemberDtos.Consent(MemberDtos.ConsentType.TERMS, "old"),
                new MemberDtos.Consent(MemberDtos.ConsentType.PRIVACY, "test-privacy"));
        assertEquals("CONSENT_VERSION_MISMATCH", assertThrows(ApiException.class,
                () -> sessions.registerSocial("Fixture", "signup@example.test", true, stale,
                        member -> member.linkKakaoAccount("signup-fixture"), java.time.Instant.now())).getCode());
        var current = List.of(new MemberDtos.Consent(MemberDtos.ConsentType.TERMS, "test-terms"), stale.getLast());
        var member = sessions.registerSocial("Fixture", "signup@example.test", true, current,
                account -> account.linkKakaoAccount("signup-fixture"), java.time.Instant.now());
        entities.flush();
        assertEquals(2, jdbc.queryForObject("select count(*) from member_consents where member_id = ?",
                Integer.class, member.getId()));
    }

    // 운영 계정과 분리된 테스트 회원을 만든다.
    private Long member(String loginId) {
        return jdbc.queryForObject("""
                insert into members(login_id, password_hash, name, email, phone_number)
                values (?, ?, 'Fixture', ?, '01000000000') returning id
                """, Long.class, loginId, passwords.encode("FixturePassword!"), loginId + "@example.test");
    }

    private String email(Long memberId) {
        return jdbc.queryForObject("select email from members where id = ?", String.class, memberId);
    }
}
