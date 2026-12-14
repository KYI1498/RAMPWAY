package com.project.rampway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RampwayAccessTokensTest {
    private static final String SECRET = "fixture-key-".repeat(8);
    private final RampwayAccessTokens tokens = new RampwayAccessTokens(SECRET, 1800);

    @Test
    void acceptsIssuedTokenWithMemberAndVersion() {
        var identity = tokens.identity(tokens.issue(15L, 4L)).orElseThrow();
        assertEquals(15L, identity.memberId());
        assertEquals(4L, identity.version());
    }

    @Test
    void rejectsSignedTokenWithoutExpiryOrVersion() {
        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String noExpiry = Jwts.builder().issuer("rampway").subject("15").claim("type", "RAMPWAY_ACCESS")
                .claim("version", 0).signWith(key, Jwts.SIG.HS512).compact();
        String noVersion = Jwts.builder().issuer("rampway").subject("15").claim("type", "RAMPWAY_ACCESS")
                .expiration(Date.from(Instant.now().plusSeconds(60))).signWith(key, Jwts.SIG.HS512).compact();
        assertTrue(tokens.identity(noExpiry).isEmpty());
        assertTrue(tokens.identity(noVersion).isEmpty());
    }
}
