package com.project.rampway.security;

import static java.time.temporal.ChronoUnit.MICROS;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.SecretKey;

// 관리자 JWT를 발급하고 서명·만료·필수 클레임을 검사한다.
@Component
public class RampwayAccessTokens {

    private static final String ISSUER = "rampway";
    private static final String TYPE = "RAMPWAY_ACCESS";

    private final SecretKey key;
    private final JwtParser parser;
    private final long validitySeconds;

    public RampwayAccessTokens(
            @Value("${RAMPWAY_ADMIN_TOKEN_SECRET:${JWT_SECRET:}}") String secret,
            @Value("${rampway.auth.access-token-validity:1800}") long validitySeconds) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 64 || validitySeconds <= 0) {
            throw new IllegalArgumentException(
                    "Rampway JWT requires a 64-byte secret and positive validity");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.parser =
                Jwts.parser().verifyWith(key).requireIssuer(ISSUER).require("type", TYPE).build();
        this.validitySeconds = validitySeconds;
    }

    // 회원 ID, 토큰 버전과 유효기간을 담은 HS512 액세스 토큰을 발급합니다.
    public String issue(Long memberId, long version) {
        Instant now = Instant.now().truncatedTo(MICROS);
        return Jwts.builder()
                .issuer(ISSUER)
                .subject(memberId.toString())
                .claim("type", TYPE)
                .claim("version", version)
                .id(UUID.randomUUID().toString())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(validitySeconds)))
                .signWith(key, Jwts.SIG.HS512)
                .compact();
    }

    // 서명과 필수 클레임을 확인해 DB 검증에 필요한 회원 식별자를 반환합니다.
    public Optional<AccessIdentity> identity(String token) {
        try {
            var signed = parser.parseSignedClaims(token);
            var claims = signed.getPayload();
            Number version = claims.get("version", Number.class);
            if (!"HS512".equals(signed.getHeader().getAlgorithm())
                    || claims.getExpiration() == null
                    || !(version instanceof Integer || version instanceof Long)
                    || version.longValue() < 0) {
                return Optional.empty();
            }
            long memberId = Long.parseLong(claims.getSubject());
            return memberId > 0
                    ? Optional.of(new AccessIdentity(memberId, version.longValue()))
                    : Optional.empty();
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    record AccessIdentity(long memberId, long version) {}

    public long validitySeconds() {
        return validitySeconds;
    }
}
