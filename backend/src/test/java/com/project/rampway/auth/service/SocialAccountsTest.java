package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.dto.SocialRedirectDtos;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 소셜 가입 단계와 제공자 응답 해석을 확인한다.
class SocialAccountsTest {
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberSessions sessions = mock(MemberSessions.class);
    private final SocialAccounts accounts = new SocialAccounts(members, sessions, mock(EntityManager.class));
    private final SocialProviderClient.Identity identity = new SocialProviderClient.Identity(
            SocialRedirectDtos.Provider.NAVER, "naver-subject", "guest@example.test", "회원", false);

    // 약관을 제출하기 전에는 계정을 생성하지 않는다.
    @Test
    void waitsForConsentBeforeSocialSignup() {
        assertEquals(SocialRedirectDtos.NextStep.SIGNUP, accounts.finish(identity, null).nextStep());
        verifyNoInteractions(sessions);
    }

    // 제공자에서 받은 이메일과 필수 약관만으로 가입하고 토큰을 발급한다.
    @Test
    void signsUpWithConsentAndNoEmailOtp() {
        var terms = List.of(new MemberDtos.Consent(MemberDtos.ConsentType.TERMS, "v1"),
                new MemberDtos.Consent(MemberDtos.ConsentType.PRIVACY, "v1"));
        var member = new Member("social-fixture", "hash", "회원", identity.email(), null, null, null, null, null);
        when(sessions.registerSocial(eq("회원"), eq(identity.email()), eq(false), eq(terms), any(), any()))
                .thenAnswer(call -> {
                    Consumer<Member> link = call.getArgument(4);
                    link.accept(member);
                    return member;
                });
        var tokens = new AuthDtos.Tokens("access", "refresh", Instant.now(), null);
        when(sessions.issue(eq(member), any())).thenReturn(tokens);

        assertEquals(tokens, accounts.finish(identity, terms).tokens());
        assertEquals("naver-subject", member.getNaverSubject());
        assertNull(member.getPhoneNumber());
    }

    // 이메일이 같아도 제공자 식별자가 연결되지 않았다면 기존 계정에 로그인시키지 않는다.
    @Test
    void emailMatchRequiresExplicitLink() {
        when(members.findByEmailIgnoreCase(identity.email())).thenReturn(Optional.of(mock(Member.class)));
        assertEquals(SocialRedirectDtos.NextStep.LINK, accounts.finish(identity, null).nextStep());
        verifyNoInteractions(sessions);
    }

    // 탈퇴한 회원의 동일 소셜 계정은 약관 동의 전까지 신규 세션을 받지 않는다.
    @Test
    void directsWithdrawnSocialAccountToSignup() {
        var member = new Member("old", "hash", "회원", identity.email(), null, null, null, null, null);
        var id = new org.springframework.beans.DirectFieldAccessor(member);
        id.setPropertyValue("id", 42L);
        member.linkNaverAccount(identity.subject());
        member.withdraw(Instant.now());
        when(members.findByNaverSubject(identity.subject())).thenReturn(Optional.of(member));
        when(members.lockById(42L)).thenReturn(Optional.of(member));
        when(members.findByEmailIgnoreCase(identity.email())).thenReturn(Optional.of(member));

        assertEquals(SocialRedirectDtos.NextStep.SIGNUP, accounts.next(identity));
        assertEquals(SocialRedirectDtos.NextStep.SIGNUP, accounts.finish(identity, null).nextStep());
        assertEquals(identity.email(), member.getEmail());
        verifyNoInteractions(sessions);
    }

    // 카카오 계정의 숫자 ID와 이메일 확인 여부를 각각 읽는다.
    @Test
    void readsKakaoNumericSubject() {
        var profile = new ObjectMapper().readTree("""
                {"id":123456789,"kakao_account":{"email":"User@example.test","is_email_valid":true,
                 "is_email_verified":true,"profile":{"nickname":"사용자"}}}
                """);
        var result = SocialProviderClient.profile(SocialRedirectDtos.Provider.KAKAO, profile);
        assertEquals("123456789", result.subject());
        assertEquals("user@example.test", result.email());
        assertTrue(result.emailVerified());
    }
}
