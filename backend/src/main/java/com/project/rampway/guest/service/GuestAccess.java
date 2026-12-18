package com.project.rampway.guest.service;

import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.dto.GuestVerificationDtos.SessionView;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

import static com.project.rampway.guest.exception.GuestVerificationException.error;
import static com.project.rampway.guest.exception.GuestVerificationException.notFound;

/** 비회원 CREATE·MANAGE 토큰을 저장하고 용도와 유효기간을 검증한다. */
@Component
public class GuestAccess {
    public static final int TOKEN_SECONDS = 1200;
    private static final Pattern AUTHORIZATION = Pattern.compile("(?i:Guest) ([A-Za-z0-9_-]{43})");
    private final JdbcTemplate jdbc;
    private final SecureRandom random = new SecureRandom();

    GuestAccess(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public String issue(UUID challengeId, String purpose, String email, Long reservationId, OffsetDateTime now) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("""
                INSERT INTO public.guest_booking_sessions
                    (email_challenge_id, purpose, email, reservation_id, token_hash, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, challengeId, purpose, email, reservationId, digest(token), now, now.plusSeconds(TOKEN_SECONDS));
        return token;
    }

    public Session create(String authorization, boolean lock) {
        Session session = find(authorization, "CREATE", lock);
        if (session.consumedAt() != null) {
            throw error(HttpStatus.CONFLICT, "GUEST_CREATE_TOKEN_USED", "Create token has already been used.");
        }
        return session;
    }

    public long manage(String authorization) {
        return find(authorization, "MANAGE", false).reservationId();
    }

    SessionView current(String authorization) {
        Session session = find(authorization, null, false);
        if (session.consumedAt() != null) {
            throw invalidToken();
        }
        return new SessionView(session.purpose(), session.reservationId(), session.expiresAt());
    }

    void revoke(String authorization) {
        Session session = find(authorization, null, true);
        jdbc.update("UPDATE public.guest_booking_sessions SET revoked_at=clock_timestamp() WHERE id=?",
                session.id());
    }

    public void requireReservation(long allowedId, long requestedId) {
        if (allowedId != requestedId) {
            throw notFound();
        }
    }

    private Session find(String authorization, String purpose, boolean lock) {
        var matcher = AUTHORIZATION.matcher(authorization == null ? "" : authorization);
        if (!matcher.matches()) {
            throw invalidToken();
        }
        String query = """
                SELECT id, email_challenge_id, purpose, email, reservation_id, consumed_at, revoked_at, expires_at
                FROM public.guest_booking_sessions WHERE token_hash = ?
                """ + (lock ? " FOR UPDATE" : "");
        Session session = jdbc.query(query, (row, index) -> new Session(row.getLong("id"),
                row.getObject("email_challenge_id", UUID.class), row.getString("purpose"),
                row.getString("email"), row.getObject("reservation_id", Long.class),
                row.getObject("consumed_at", OffsetDateTime.class), row.getObject("revoked_at", OffsetDateTime.class),
                row.getObject("expires_at", OffsetDateTime.class)), digest(matcher.group(1)))
                .stream().findFirst().orElseThrow(GuestAccess::invalidToken);
        OffsetDateTime now = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
        if (session.revokedAt() != null || !session.expiresAt().isAfter(now)) {
            throw invalidToken();
        }
        if (purpose != null && !purpose.equals(session.purpose())) {
            throw error(HttpStatus.FORBIDDEN, "GUEST_TOKEN_SCOPE_MISMATCH", "Token does not authorize this operation.");
        }
        return session;
    }

    private static GuestVerificationException invalidToken() {
        return error(HttpStatus.UNAUTHORIZED, "INVALID_GUEST_TOKEN", "The guest token is missing or expired.");
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Cannot hash guest token", exception);
        }
    }

    public record Session(long id, UUID challengeId, String purpose, String email, Long reservationId,
                   OffsetDateTime consumedAt, OffsetDateTime revokedAt, OffsetDateTime expiresAt) {}
}
