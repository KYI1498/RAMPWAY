package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.SocialRedirectDtos.Provider;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.io.Serializable;
import java.net.URI;
import java.util.Locale;
import org.springframework.core.env.Environment;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

// 제공자별 고정 OAuth 주소에만 인증 코드와 서버 키를 보낸다.
@Component
public class SocialProviderClient {
    private final Environment env;
    private final GoogleIdentity google;
    private final RestClient http;

    public SocialProviderClient(Environment env, GoogleIdentity google) {
        this.env = env;
        this.google = google;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000);
        factory.setReadTimeout(5000);
        this.http = RestClient.builder().requestFactory(factory).build();
    }

    // Google은 인증 코드를 브라우저 요청과 연결하기 위해 PKCE도 적용한다.
    public URI authorize(Provider provider, String state, String challenge) {
        Settings settings = settings(provider);
        var uri = UriComponentsBuilder.fromUriString(settings.authorizeUrl())
                .queryParam("client_id", settings.clientId()).queryParam("redirect_uri", settings.callback())
                .queryParam("response_type", "code").queryParam("state", state);
        if (provider == Provider.GOOGLE) {
            uri.queryParam("scope", "openid email profile").queryParam("code_challenge", challenge)
                    .queryParam("code_challenge_method", "S256");
        }
        return uri.build().encode().toUri();
    }

    public Identity exchange(Provider provider, String code, String state, String verifier) {
        Settings settings = settings(provider);
        var form = new LinkedMultiValueMap<String, String>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", settings.clientId());
        if (!settings.secret().isBlank()) form.add("client_secret", settings.secret());
        form.add("redirect_uri", settings.callback());
        form.add("code", code);
        if (provider == Provider.NAVER) form.add("state", state);
        if (provider == Provider.GOOGLE) form.add("code_verifier", verifier);
        try {
            JsonNode tokens = http.post().uri(settings.tokenUrl()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form).retrieve().body(JsonNode.class);
            if (tokens == null) throw ApiException.unauthorized();
            if (provider == Provider.GOOGLE) {
                String idToken = tokens.path("id_token").asString("");
                if (idToken.isBlank()) throw ApiException.unauthorized();
                var identity = google.verify(idToken);
                return new Identity(provider, identity.subject(), identity.email(), identity.name(), identity.authoritativeEmail());
            }
            String accessToken = tokens.path("access_token").asString("");
            if (accessToken.isBlank()) throw ApiException.unauthorized();
            JsonNode profile = http.get().uri(settings.profileUrl()).headers(h -> h.setBearerAuth(accessToken))
                    .retrieve().body(JsonNode.class);
            if (profile == null) throw ApiException.unauthorized();
            return profile(provider, profile);
        } catch (RestClientException exception) {
            throw new ApiException(ErrorCode.SOCIAL_PROVIDER_ERROR);
        }
    }

    // 네이버의 이메일 응답에는 검증 여부가 없으므로 비밀번호 복구용 인증 주소로 승격하지 않는다.
    static Identity profile(Provider provider, JsonNode profile) {
        if (provider == Provider.NAVER && "00".equals(profile.path("resultcode").asString(""))) {
            var user = profile.path("response");
            return identity(provider, user.path("id").asString(""), user.path("email").asString(""),
                    user.path("name").asString(""), false);
        }
        if (provider == Provider.KAKAO && profile.path("id").isIntegralNumber()) {
            var account = profile.path("kakao_account");
            return identity(provider, profile.path("id").asString(""), account.path("email").asString(""),
                    account.path("profile").path("nickname").asString(""),
                    account.path("is_email_verified").asBoolean(false) && account.path("is_email_valid").asBoolean(false));
        }
        throw ApiException.unauthorized();
    }

    private static Identity identity(Provider provider, String subject, String email, String name, boolean verified) {
        if (subject.isBlank() || subject.length() > 255) throw ApiException.unauthorized();
        String address = email.strip().toLowerCase(Locale.ROOT);
        if (address.length() > 255 || !address.matches("[^\\s@]+@[^\\s@]+\\.[^\\s@]+")) address = null;
        return new Identity(provider, subject, address, name, verified);
    }

    private Settings settings(Provider provider) {
        String prefix = "RAMPWAY_" + provider.name();
        String clientId = env.getProperty(prefix + "_CLIENT_ID", "").strip();
        String secret = env.getProperty(prefix + "_CLIENT_SECRET", "").strip();
        String base = env.getProperty("RAMPWAY_SOCIAL_CALLBACK_BASE_URL", "").strip().replaceAll("/+$", "");
        if (clientId.isBlank() || base.isBlank() || (provider != Provider.KAKAO && secret.isBlank())) {
            throw new ApiException(ErrorCode.SOCIAL_PROVIDER_UNAVAILABLE);
        }
        String callback = base + "/api/auth/social/" + provider.name().toLowerCase(Locale.ROOT) + "/callback";
        return switch (provider) {
            case GOOGLE -> new Settings(clientId, secret, callback, "https://accounts.google.com/o/oauth2/v2/auth",
                    "https://oauth2.googleapis.com/token", "");
            case NAVER -> new Settings(clientId, secret, callback, "https://nid.naver.com/oauth2.0/authorize",
                    "https://nid.naver.com/oauth2.0/token", "https://openapi.naver.com/v1/nid/me");
            case KAKAO -> new Settings(clientId, secret, callback, "https://kauth.kakao.com/oauth/authorize",
                    "https://kauth.kakao.com/oauth/token", "https://kapi.kakao.com/v2/user/me");
        };
    }

    private record Settings(String clientId, String secret, String callback, String authorizeUrl,
                            String tokenUrl, String profileUrl) {}
    public record Identity(Provider provider, String subject, String email, String name,
                           boolean emailVerified) implements Serializable {}
}
