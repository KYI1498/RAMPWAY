package com.project.rampway.security;

import com.project.rampway.common.exception.ApiException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;

// 서명 JWT와 DB 저장용 토큰 MAC을 생성하고 검증한다.
@Component
public class JwtTokens {
    // 세션 만료와 토큰 만료를 함께 적용한다.
    public static final Duration ACCESS_TTL = Duration.ofMinutes(30);
    public static final Duration REFRESH_TTL = Duration.ofDays(14);
    public static final Duration GUEST_TTL = Duration.ofMinutes(20);
    private static final String ISSUER = "rampway";

    // JWT 서명 키와 저장용 MAC 키는 용도별로 파생한다.
    private final byte[] signingKey;
    private final byte[] storageKey;
    private final NimbusJwtDecoder decoder;

    // 외부에서 제공한 최소 256비트 Base64 키를 사용한다.
    public JwtTokens(@Value("${rampway.security.secret}") String secret) {
        byte[] masterKey = Base64.getDecoder().decode(secret);
        if (masterKey.length < 32) {
            throw new IllegalArgumentException("RAMPWAY_TOKEN_SECRET에는 32바이트 이상의 Base64 키가 필요합니다.");
        }
        signingKey = mac(masterKey, "rampway:jwt:v1");
        storageKey = mac(masterKey, "rampway:storage:v1");
        decoder = NimbusJwtDecoder.withSecretKey(new SecretKeySpec(signingKey, "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
    }

    // 토큰의 종류와 세션 식별자를 서명된 클레임에 담는다.
    public String issue(String kind, String subject, Long sessionId, Instant now, Instant expiresAt) {
        JWTClaimsSet claims = new JWTClaimsSet.Builder().issuer(ISSUER).subject(subject)
                .jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now))
                .expirationTime(Date.from(expiresAt)).claim("kind", kind).claim("sid", sessionId).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        try {
            jwt.sign(new MACSigner(signingKey));
            return jwt.serialize();
        } catch (JOSEException exception) {
            throw new IllegalStateException("JWT 서명 실패", exception);
        }
    }

    // 서명과 발급자와 만료 검증을 공통으로 적용한다.
    public Jwt decode(String token) {
        try {
            Jwt jwt = decoder.decode(token);
            if (jwt.getExpiresAt() == null || !Instant.now().isBefore(jwt.getExpiresAt())) {
                throw ApiException.unauthorized();
            }
            return jwt;
        } catch (JwtException | IllegalArgumentException exception) {
            throw ApiException.unauthorized();
        }
    }

    // 원문 JWT와 이메일 인증번호를 DB에 저장하지 않는다.
    public String digest(String scope, String value) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(mac(storageKey, scope + ":" + value));
    }

    // 호출마다 독립적인 MAC 인스턴스를 사용한다.
    private static byte[] mac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.GeneralSecurityException exception) {
            throw new IllegalStateException("MAC 생성 실패", exception);
        }
    }
}
