package com.project.rampway.security;

import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

/** 회원 ID와 토큰 버전을 담은 JWT를 발급하고 검증합니다. */
@Component
public class RampwayAccessTokens {

    private static final String ISSUER = "rampway";
    private static final String TYPE = "RAMPWAY_ACCESS";

    private final SecretKey key;
    private final JwtParser parser;
    private final long validitySeconds;

    public RampwayAccessTokens(@Value("${rampway.auth.jwt-secret:${jwt.secret}}") String secret,
                               @Value("${rampway.auth.access-token-validity:1800}") long validitySeconds) {
        byte[] secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        if (secretBytes.length < 64 || validitySeconds <= 0) {
            throw new IllegalArgumentException("Rampway JWT requires a 64-byte secret and positive validity");
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.parser = Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ISSUER)
                .require("type", TYPE)
                .build();
        this.validitySeconds = validitySeconds;
    }

    public String issue(Long memberId, long version) {
        Instant now = Instant.now();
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

    public Optional<AccessIdentity> identity(String token) {
        try {
            var claims = parser.parseSignedClaims(token).getPayload();
            Number version = claims.get("version", Number.class);
            return Optional.of(new AccessIdentity(Long.valueOf(claims.getSubject()), version == null ? 0 : version.longValue()));
        } catch (JwtException | IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    record AccessIdentity(long memberId, long version) {}

    public long validitySeconds() {
        return validitySeconds;
    }
}
