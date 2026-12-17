package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.entity.GuestEmailChallenge;
import com.project.rampway.auth.repository.GuestBookingSessionRepository;
import com.project.rampway.auth.repository.GuestEmailChallengeRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.security.JwtTokens;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

// 주문번호와 등록 이메일 인증은 한 번의 OTP로 대표 예약에 연결한다.
class GuestOrderAuthenticationTest {
    @Test
    void issuesOneManageTokenForTheOrderRoot() {
        var challenges = mock(GuestEmailChallengeRepository.class);
        var reservations = mock(ReservationRepository.class);
        var tokens = mock(JwtTokens.class);
        var guest = new GuestSessions(challenges, mock(GuestBookingSessionRepository.class), reservations,
                tokens, mock(JdbcTemplate.class), mock(ApplicationEventPublisher.class),
                mock(jakarta.persistence.EntityManager.class));
        when(reservations.findGuestReservationIdByOrderNumber("RW-order", "guest@example.test")).thenReturn(Optional.of(42L));
        when(tokens.digest(anyString(), anyString())).thenReturn("otp-mac");
        when(tokens.issue(eq("guest"), anyString(), isNull(), any(), any())).thenReturn("manage-token");

        var started = guest.start(new AuthDtos.ChallengeRequest("Guest@example.test", AuthDtos.Purpose.MANAGE, "RW-order"));
        var challenge = ArgumentCaptor.forClass(GuestEmailChallenge.class);
        verify(challenges).save(challenge.capture());
        when(challenges.lockById(started.challengeId())).thenReturn(Optional.of(challenge.getValue()));
        var result = guest.verify(new AuthDtos.Verify(started.challengeId(), "123456"));

        assertEquals("MANAGE", result.session().purpose());
        assertEquals(42L, result.session().reservationId());
        assertEquals("manage-token", result.accessToken());
        verify(reservations, never()).findByReservationNumberAndBookerEmailAndBookerType(anyString(), anyString(), anyString());
    }

    // 여섯 번째 재발송은 발송하지 않고 기존 인증번호의 ID와 만료 시각을 유지한다.
    @Test
    void keepsTheActiveChallengeAfterFiveResends() {
        var challenges = mock(GuestEmailChallengeRepository.class);
        var mail = mock(ApplicationEventPublisher.class);
        var guest = new GuestSessions(challenges, mock(GuestBookingSessionRepository.class),
                mock(ReservationRepository.class), mock(JwtTokens.class), mock(JdbcTemplate.class),
                mail, mock(jakarta.persistence.EntityManager.class));
        var challenge = new GuestEmailChallenge();
        challenge.setId(java.util.UUID.randomUUID());
        challenge.setEmail("guest@example.test");
        challenge.setPurpose("CREATE");
        challenge.setExpiresAt(java.time.Instant.now().plusSeconds(300));
        challenge.setResendCount(5);
        when(challenges.findById(challenge.getId())).thenReturn(Optional.of(challenge));
        when(challenges.lockById(challenge.getId())).thenReturn(Optional.of(challenge));

        assertEquals(new AuthDtos.ChallengeResponse(challenge.getId(), challenge.getExpiresAt()),
                guest.resend(challenge.getId()));
        verify(challenges, never()).save(any());
        verifyNoInteractions(mail);
    }
}
