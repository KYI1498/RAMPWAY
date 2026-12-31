package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.dto.GoogleAuthDtos;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 일반 가입 이메일 OTP가 Google 가입에 잘못 적용되지 않는지 검증한다.
class GoogleSessionsTest {
    private final GoogleIdentity identities = mock(GoogleIdentity.class);
    private final MemberRepository members = mock(MemberRepository.class);
    private final MemberSessions sessions = mock(MemberSessions.class);
    private final GoogleSessions google = new GoogleSessions(identities, members, sessions,
            mock(PasswordEncoder.class), mock(EntityManager.class));

    @Test
    void acceptsGoogleSignupWithoutLocalOtp() {
        // Google에서 소유권을 확인한 이메일과 별도 이메일 OTP가 없는 프로필이다.
        var signup = signup("crew@gmail.com");
        var member = new Member("crew", "fixture-hash", "Crew", "crew@gmail.com",
                "01011112222", null, null, "google-sub", java.time.Instant.EPOCH);
        when(identities.verify("google-token")).thenReturn(
                new GoogleIdentity.Identity("google-sub", "crew@gmail.com", "Crew", true));
        when(sessions.register(signup.profile(), "crew@gmail.com", "google-sub")).thenReturn(member);
        var tokens = mock(AuthDtos.Tokens.class);
        when(sessions.issue(eq(member), any())).thenReturn(tokens);

        assertEquals(GoogleAuthDtos.NextStep.LOGIN, google.signup(signup).nextStep());
        verify(sessions).register(signup.profile(), "crew@gmail.com", "google-sub");
    }

    @Test
    void rejectsEmailDifferentFromGoogleIdentity() {
        // 다른 이메일을 제출하면 가입과 토큰 발급이 일어나지 않는다.
        when(identities.verify("google-token")).thenReturn(
                new GoogleIdentity.Identity("google-sub", "crew@gmail.com", "Crew", true));
        assertThrows(ApiException.class, () -> google.signup(signup("someone-else@gmail.com")));
        verifyNoInteractions(sessions);
    }

    // 일반 가입과 공유하는 필드에 이메일 증명만 넣지 않는다.
    private static GoogleAuthDtos.Signup signup(String email) {
        var profile = new MemberDtos.Signup("crew", "safe-test-pass", "Crew", null, null, email, "01011112222",
                List.of(new MemberDtos.Consent(MemberDtos.ConsentType.TERMS, "1"),
                        new MemberDtos.Consent(MemberDtos.ConsentType.PRIVACY, "1")), null);
        return new GoogleAuthDtos.Signup("google-token", profile);
    }
}
