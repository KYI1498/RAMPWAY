package com.project.rampway.auth.dto;

import com.project.rampway.security.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

// 인증 API에서 사용하는 요청·응답 계약을 정의한다.
public final class AuthDtos {
    private AuthDtos() {}

    // 프런트 로그인 화면은 loginId와 password를 전송한다.
    public record Login(@NotBlank @Size(max = 50) String loginId,
                        @NotBlank @Size(max = 72) String password) {}

    // 로그아웃과 갱신은 저장된 세션과 대조할 토큰을 받는다.
    public record Refresh(@NotBlank @Size(max = 2048) String refreshToken) {}

    // 로그인 응답에 프런트가 사용하는 회원 표시 정보를 담는다.
    public record MemberInfo(Long id, String loginId, String name, Role role) {}
    public record Tokens(String accessToken, String refreshToken, Instant expiresAt, MemberInfo member) {}

    // 비회원 본인확인 목적과 예약 번호를 구분한다.
    public enum Purpose { CREATE, MANAGE }
    public record ChallengeRequest(@NotBlank @Email @Size(max = 255) String email,
                                   @NotNull Purpose purpose,
                                   @com.fasterxml.jackson.annotation.JsonAlias("orderNumber")
                                   @Size(max = 50) String reservationNumber,
                                   @Size(max = 30) String plateNumber,
                                   java.time.LocalDate operationDate) {
        public ChallengeRequest(String email, Purpose purpose, String reservationNumber) {
            this(email, purpose, reservationNumber, null, null);
        }
    }
    public record ChallengeId(@NotNull UUID challengeId) {}
    public record Verify(@NotNull UUID challengeId, @NotBlank @Pattern(regexp = "[0-9]{6}") String code) {}
    public record ChallengeResponse(UUID challengeId, Instant expiresAt) {}

    // 가입 이메일 코드 요청 및 가입 제출용 이메일 증명을 반환한다.
    public record SignupEmail(@NotBlank @Email @Size(max = 255) String email) {}
    public record SignupProof(String emailVerificationToken, Instant expiresAt) {}

    // 이메일 인증은 예약 범위가 제한된 단기 토큰을 반환한다.
    public record GuestToken(String accessToken, GuestSession session) {}
    public record GuestSession(String purpose, String email, Long reservationId, Instant expiresAt) {}
}
