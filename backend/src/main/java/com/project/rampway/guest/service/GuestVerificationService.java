package com.project.rampway.guest.service;

import com.project.rampway.guest.dto.GuestVerificationDtos.Challenge;
import com.project.rampway.guest.dto.GuestVerificationDtos.SessionView;
import com.project.rampway.guest.dto.GuestVerificationDtos.Verification;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.gateway.GuestEmailGateway;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/** 비회원 이메일 인증번호의 발급·검증과 예약용 토큰 발급을 처리합니다. */
@Service
public class GuestVerificationService {
    private static final int CODE_SECONDS = 300;
    private static final int MAX_FAILURES = 5;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final GuestEmailGateway mail;
    private final GuestVerificationRateLimiter rateLimiter;
    private final GuestAccess tokens;
    private final byte[] codeKey;
    private final SecureRandom random = new SecureRandom();

    GuestVerificationService(JdbcTemplate jdbc, PlatformTransactionManager transactionManager,
                             GuestEmailGateway mail, GuestVerificationRateLimiter rateLimiter, GuestAccess tokens,
                             @Value("${rampway.guest.code-key:}") String codeKey) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.mail = mail;
        this.rateLimiter = rateLimiter;
        this.tokens = tokens;
        this.codeKey = codeKey.getBytes(StandardCharsets.UTF_8);
    }

    public SessionView currentSession(String authorization) {
        return tokens.current(authorization);
    }

    public void endSession(String authorization) {
        transaction.executeWithoutResult(status -> tokens.revoke(authorization));
    }

    public Challenge request(String purpose, String rawEmail, String reservationNumber, String ip) {
        if (!"CREATE".equals(purpose) && !"MANAGE".equals(purpose)) {
            throw GuestVerificationException.invalidRequest();
        }
        boolean manage = purpose.equals("MANAGE");
        if (manage ? reservationNumber == null || reservationNumber.isBlank() || reservationNumber.length() > 50
                : reservationNumber != null) {
            throw GuestVerificationException.invalidRequest();
        }
        String email = normalizeEmail(rawEmail);
        rateLimiter.consume("send:ip:" + ip, 20);
        rateLimiter.consume("send:email:" + email, 5);
        ensureConfigured();

        UUID challengeId = UUID.randomUUID();
        String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
        Boolean stored = transaction.execute(status -> {
            Long reservationId = manage ? findGuestReservation(reservationNumber, email) : null;
            if (manage && reservationId == null) {
                return false;
            }
            lockChallengeScope(purpose, email, reservationId);
            jdbc.update("""
                    UPDATE public.guest_email_challenges
                    SET revoked_at = clock_timestamp()
                    WHERE purpose = ? AND email = ?
                      AND reservation_id IS NOT DISTINCT FROM CAST(? AS bigint)
                      AND consumed_at IS NULL AND revoked_at IS NULL AND expires_at > clock_timestamp()
                    """, purpose, email, reservationId);
            jdbc.update("""
                    INSERT INTO public.guest_email_challenges
                        (id, purpose, email, reservation_id, code_mac, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, statement_timestamp(),
                            statement_timestamp() + ? * interval '1 second')
                    """, challengeId, purpose, email, reservationId, codeMac(challengeId, code), CODE_SECONDS);
            return true;
        });

        if (Boolean.TRUE.equals(stored) && !mail.sendCode(email, code)) {
            jdbc.update("""
                    UPDATE public.guest_email_challenges SET revoked_at = clock_timestamp()
                    WHERE id = ? AND consumed_at IS NULL AND revoked_at IS NULL
                    """, challengeId);
            if (!manage) {
                throw GuestVerificationException.unavailable();
            }
        }
        return new Challenge(challengeId, CODE_SECONDS);
    }

    public Verification verify(UUID challengeId, String code, String ip) {
        if (challengeId == null || code == null || !code.matches("[0-9]{6}")) {
            throw GuestVerificationException.invalidRequest();
        }
        rateLimiter.consume("verify:ip:" + ip, 60);
        ensureConfigured();
        Verification verification = transaction.execute(status -> verifyLocked(challengeId, code));
        if (verification == null) {
            // 오류를 반환하기 전에 잘못 입력한 횟수를 커밋해 다음 요청에도 반영한다.
            throw GuestVerificationException.invalidVerification();
        }
        return verification;
    }

    private Verification verifyLocked(UUID challengeId, String code) {
        StoredChallenge challenge = jdbc.query("""
                SELECT purpose, email, reservation_id, code_mac, failed_attempts,
                       expires_at, consumed_at, revoked_at
                FROM public.guest_email_challenges WHERE id = ? FOR UPDATE
                """, (row, index) -> new StoredChallenge(row.getString("purpose"), row.getString("email"),
                        row.getObject("reservation_id", Long.class), row.getString("code_mac"),
                        row.getInt("failed_attempts"), row.getObject("expires_at", OffsetDateTime.class),
                        row.getObject("consumed_at", OffsetDateTime.class),
                        row.getObject("revoked_at", OffsetDateTime.class)),
                challengeId).stream().findFirst().orElse(null);

        if (challenge == null || challenge.consumedAt() != null || challenge.revokedAt() != null
                || challenge.failedAttempts() >= MAX_FAILURES) {
            return null;
        }
        OffsetDateTime verifiedAt = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
        if (verifiedAt == null || !verifiedAt.isBefore(challenge.expiresAt())) {
            return null;
        }
        rateLimiter.consume("verify:email:" + challenge.email(), 25);
        byte[] actual = codeMac(challengeId, code).getBytes(StandardCharsets.US_ASCII);
        byte[] expected = challenge.codeMac().getBytes(StandardCharsets.US_ASCII);
        if (!MessageDigest.isEqual(expected, actual)) {
            jdbc.update("""
                    UPDATE public.guest_email_challenges SET failed_attempts = failed_attempts + 1
                    WHERE id = ?
                    """, challengeId);
            return null;
        }
        jdbc.update("UPDATE public.guest_email_challenges SET consumed_at = ? WHERE id = ?",
                verifiedAt, challengeId);
        String token = tokens.issue(challengeId, challenge.purpose(), challenge.email(),
                challenge.reservationId(), verifiedAt);
        return new Verification(token, challenge.purpose(), GuestAccess.TOKEN_SECONDS, challenge.reservationId());
    }

    private Long findGuestReservation(String reservationNumber, String email) {
        return jdbc.query("""
                SELECT id FROM public.reservations
                WHERE reservation_number = ? AND booker_email = ? AND booker_type = 'GUEST'
                """, (row, index) -> row.getLong("id"), reservationNumber, email).stream()
                .findFirst().orElse(null);
    }

    private void lockChallengeScope(String purpose, String email, Long reservationId) {
        String scope = "guest-email:" + purpose + ":" + email + ":" + reservationId;
        jdbc.query("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))",
                (RowCallbackHandler) row -> {}, scope);
    }

    private String codeMac(UUID challengeId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeKey, "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal((challengeId + ":" + code)
                    .getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Cannot calculate verification code MAC", exception);
        }
    }

    private void ensureConfigured() {
        if (codeKey.length < 32) {
            throw GuestVerificationException.unavailable();
        }
    }

    public static String normalizeEmail(String input) {
        String email = input == null ? "" : input.strip().toLowerCase(Locale.ROOT);
        if (email.length() > 255 || !email.matches("[^\\s@]+@[^\\s@]+")) {
            throw GuestVerificationException.invalidRequest();
        }
        try {
            InternetAddress address = new InternetAddress(email, true);
            address.validate();
            if (!email.equals(address.getAddress())) {
                throw GuestVerificationException.invalidRequest();
            }
        } catch (AddressException exception) {
            throw GuestVerificationException.invalidRequest();
        }
        return email;
    }

    private record StoredChallenge(String purpose, String email, Long reservationId, String codeMac,
                                   int failedAttempts, OffsetDateTime expiresAt, OffsetDateTime consumedAt,
                                   OffsetDateTime revokedAt) {}
}
