package com.project.rampway.auth.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.time.Instant;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

// Google 공개키로 ID 토큰을 검증하며 계정 식별에는 sub만 사용한다.
@Component
public class GoogleIdentity {
    private final String clientId;
    private final NimbusJwtDecoder decoder;

    public GoogleIdentity(@Value("${RAMPWAY_GOOGLE_CLIENT_ID:}") String clientId) {
        this.clientId = clientId.strip();
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(3000);
        requests.setReadTimeout(3000);
        decoder = NimbusJwtDecoder.withJwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                .jwsAlgorithm(SignatureAlgorithm.RS256).restOperations(new RestTemplate(requests)).build();
    }

    // 서명, Google 발급자, 현재 앱 대상, 만료 및 검증된 이메일을 확인한다.
    Identity verify(String idToken) {
        if (clientId.isEmpty()) {
            throw new ApiException(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
        }
        try {
            var jwt = decoder.decode(idToken);
            String issuer = jwt.getClaimAsString("iss");
            String subject = jwt.getSubject();
            String email = jwt.getClaimAsString("email");
            String azp = jwt.getClaimAsString("azp");
            if (!"https://accounts.google.com".equals(issuer) && !"accounts.google.com".equals(issuer)) {
                throw ApiException.unauthorized();
            }
            if (jwt.getAudience() == null || !jwt.getAudience().contains(clientId)
                    || (azp != null && !clientId.equals(azp)) || !Boolean.TRUE.equals(jwt.getClaimAsBoolean("email_verified"))
                    || subject == null || subject.isBlank() || subject.length() > 255
                    || email == null || email.length() > 255 || !email.contains("@")
                    || jwt.getExpiresAt() == null || !Instant.now().isBefore(jwt.getExpiresAt())) {
                throw ApiException.unauthorized();
            }
            String normalized = email.strip().toLowerCase(Locale.ROOT);
            // Gmail과 Workspace는 Google이 해당 이메일 주소의 소유권을 보증한다.
            boolean authoritative = normalized.endsWith("@gmail.com") || jwt.hasClaim("hd");
            return new Identity(subject, normalized, jwt.getClaimAsString("name"), authoritative);
        } catch (JwtException | IllegalArgumentException exception) {
            throw ApiException.unauthorized();
        }
    }

    // 계정 서비스에 검증을 통과한 값만 넘긴다.
    record Identity(String subject, String email, String name, boolean authoritativeEmail) {}
}
