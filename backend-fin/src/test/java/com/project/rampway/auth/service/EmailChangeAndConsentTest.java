package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberConsentRepository;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.JwtTokens;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 메일 서버 없이도 주소 갱신 경계와 오래된 약관 거절을 검증한다.
class EmailChangeAndConsentTest {
    private final MemberRepository members = mock(MemberRepository.class);
    private final GuestSessions challenges = mock(GuestSessions.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final MemberEmailChanges changes = new MemberEmailChanges(members, challenges, passwords);

    @Test
    void keepsCurrentAddressUntilTheNewAddressIsVerified() {
        Member member = activeMember();
        when(passwords.matches("password", "hash")).thenReturn(true);
        var issued = new AuthDtos.ChallengeResponse(UUID.randomUUID(), Instant.now().plusSeconds(300));
        when(challenges.startEmailChange(1L, "new@example.test")).thenReturn(issued);
        assertEquals(issued, changes.start(1L, new MemberDtos.EmailChange("NEW@example.test", "password")));
        assertEquals("old@example.test", member.getEmail());
        var request = new AuthDtos.Verify(issued.challengeId(), "123456");
        when(challenges.consumeEmailChange(1L, request)).thenReturn("new@example.test");
        assertEquals("new@example.test", changes.confirm(1L, request).email());
        assertNotNull(member.getEmailVerifiedAt());
    }

    @Test
    void blocksSocialLinkedMemberBeforeSendingOrConsumingCode() {
        activeMember().linkNaverAccount("naver-subject");
        assertEquals("SOCIAL_EMAIL_CHANGE_FORBIDDEN", assertThrows(ApiException.class,
                () -> changes.start(1L, new MemberDtos.EmailChange("new@example.test", "password"))).getCode());
        assertEquals("SOCIAL_EMAIL_CHANGE_FORBIDDEN", assertThrows(ApiException.class,
                () -> changes.confirm(1L, new AuthDtos.Verify(UUID.randomUUID(), "123456"))).getCode());
        verifyNoInteractions(challenges, passwords);
    }

    @Test
    void rejectsOldTermsForBothRegistrationPaths() {
        var service = new MemberSessions(members, mock(RefreshSessionRepository.class), mock(JwtTokens.class),
                passwords, mock(EntityManager.class), mock(MemberConsentRepository.class), challenges,
                "terms-current", "privacy-current");
        var stale = List.of(new MemberDtos.Consent(MemberDtos.ConsentType.TERMS, "terms-old"),
                new MemberDtos.Consent(MemberDtos.ConsentType.PRIVACY, "privacy-current"));
        var signup = new MemberDtos.Signup("member", "password", "Name", null, null, "new@example.test",
                "01000000000", stale, "proof");
        assertEquals("CONSENT_VERSION_MISMATCH", assertThrows(ApiException.class,
                () -> service.register(signup, signup.email(), null)).getCode());
        assertEquals("CONSENT_VERSION_MISMATCH", assertThrows(ApiException.class,
                () -> service.registerSocial("Name", signup.email(), true, stale, account -> {}, Instant.now()))
                .getCode());
        verifyNoInteractions(members);
    }

    // 일반 가입과 동일한 기본 상태의 회원을 잠금 조회 결과로 준비한다.
    private Member activeMember() {
        var member = new Member("member", "hash", "Name", "old@example.test", "01000000000",
                null, null, null, Instant.now());
        when(members.lockById(1L)).thenReturn(Optional.of(member));
        return member;
    }
}
