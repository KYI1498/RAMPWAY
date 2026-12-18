package com.project.rampway.guest.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

/** 비회원 이메일 인증과 예약 세션의 요청·응답을 정의합니다. */
public final class GuestVerificationDtos {
    private GuestVerificationDtos() {}

    public record ChallengeRequest(String purpose, String email, String reservationNumber) {}

    public record VerifyRequest(UUID challengeId, Object code) {}

    public record Challenge(UUID challengeId, int expiresIn) {}

    public record Verification(String guestToken, String purpose, int expiresIn, Long reservationId) {}

    public record SessionView(String purpose, Long reservationId, OffsetDateTime expiresAt) {}
}
