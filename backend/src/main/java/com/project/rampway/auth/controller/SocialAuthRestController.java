package com.project.rampway.auth.controller;

import com.project.rampway.auth.dto.SocialRedirectDtos;
import com.project.rampway.auth.dto.SocialRedirectDtos.Provider;
import com.project.rampway.auth.service.SocialAccounts;
import com.project.rampway.auth.service.SocialProviderClient;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.io.Serializable;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.UriComponentsBuilder;

// OAuth 전용 임시 브라우저 세션을 사용하며 RampWay 토큰은 JSON 응답으로만 전달한다.
@RestController
@RequestMapping("/api/auth/social")
public class SocialAuthRestController {
    private static final String STATE = "rampway.social.state";
    private static final String HANDOFF = "rampway.social.handoff";
    private final SocialProviderClient providers;
    private final SocialAccounts accounts;
    private final String frontendUrl;

    public SocialAuthRestController(SocialProviderClient providers, SocialAccounts accounts,
            @Value("${RAMPWAY_SOCIAL_FRONTEND_URL:http://localhost:5174/auth/social/complete}") String frontendUrl) {
        this.providers = providers;
        this.accounts = accounts;
        this.frontendUrl = frontendUrl;
    }

    // 제공자·state·만료 시각과 Google PKCE 검증 값을 같은 브라우저에 임시 연결한다.
    @GetMapping("/{provider}/authorize")
    public ResponseEntity<Void> authorize(@PathVariable("provider") String name, HttpServletRequest request) {
        Provider provider = provider(name);
        String state = UUID.randomUUID().toString();
        String verifier = UUID.randomUUID().toString() + UUID.randomUUID();
        URI destination = providers.authorize(provider, state, challenge(verifier));
        HttpSession session = request.getSession();
        synchronized (session) {
            session.removeAttribute(HANDOFF);
            session.setAttribute(STATE, new Attempt(provider, state, verifier, Instant.now().plusSeconds(600)));
        }
        return redirect(destination);
    }

    // 동일 브라우저에서 시작한 요청의 콜백만 허용하고 state는 한 번만 소비한다.
    @GetMapping("/{provider}/callback")
    public ResponseEntity<Void> callback(@PathVariable("provider") String name,
            @RequestParam(name = "code", required = false) String code,
            @RequestParam(name = "state", required = false) String state,
            @RequestParam(name = "error", required = false) String error,
            HttpServletRequest request) {
        try {
            Provider provider = provider(name);
            HttpSession session = requireSession(request);
            synchronized (session) {
                var attempt = (Attempt) session.getAttribute(STATE);
                if (attempt == null || attempt.provider() != provider || !attempt.state().equals(state)
                        || !Instant.now().isBefore(attempt.expiresAt())) throw invalidSession();
                session.removeAttribute(STATE);
                if (error != null) return frontend("errorCode", "SOCIAL_AUTH_CANCELLED");
                if (code == null || code.isBlank() || code.length() > 4096) throw invalidSession();
                var identity = providers.exchange(provider, code, state, attempt.verifier());
                var next = accounts.next(identity);
                request.changeSessionId();
                session.setAttribute(HANDOFF, new Pending(identity, Instant.now().plusSeconds(300)));
                return frontend("nextStep", next.name());
            }
        } catch (ApiException exception) {
            return frontend("errorCode", exception.getCode());
        }
    }

    // 가입 동의 또는 로그인 교환에 성공하면 임시 인증을 소비한다.
    @PostMapping(value = "/session", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SocialRedirectDtos.SessionResult> finish(HttpServletRequest request,
            @RequestBody @Valid SocialRedirectDtos.Finish input) {
        HttpSession session = requireSession(request);
        synchronized (session) {
            try {
                var result = accounts.finish(pending(session).identity(), input.consents());
                if (result.tokens() != null) session.invalidate();
                return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
            } catch (DataIntegrityViolationException exception) {
                throw new ApiException(ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED, "이미 사용 중인 이메일 또는 소셜 계정입니다.");
            }
        }
    }

    @PostMapping("/link")
    public ResponseEntity<Void> link(HttpServletRequest request, @AuthenticationPrincipal SessionPrincipal actor) {
        HttpSession session = requireSession(request);
        synchronized (session) {
            try {
                accounts.link(actor, pending(session).identity());
                session.invalidate();
                return ResponseEntity.noContent().build();
            } catch (DataIntegrityViolationException exception) {
                throw new ApiException(ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED, "이미 사용 중인 소셜 계정입니다.");
            }
        }
    }

    private HttpSession requireSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) throw invalidSession();
        return session;
    }

    private Pending pending(HttpSession session) {
        var pending = (Pending) session.getAttribute(HANDOFF);
        if (pending == null || !Instant.now().isBefore(pending.expiresAt())) throw invalidSession();
        return pending;
    }

    private Provider provider(String name) {
        try {
            return Provider.valueOf(name.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new ApiException(ErrorCode.SOCIAL_PROVIDER_NOT_FOUND);
        }
    }

    private ApiException invalidSession() {
        return new ApiException(ErrorCode.SOCIAL_SESSION_INVALID);
    }

    private ResponseEntity<Void> frontend(String key, String value) {
        return redirect(UriComponentsBuilder.fromUriString(frontendUrl).queryParam(key, value).build().toUri());
    }

    private ResponseEntity<Void> redirect(URI destination) {
        return ResponseEntity.status(HttpStatus.FOUND).location(destination).cacheControl(CacheControl.noStore()).build();
    }

    private String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record Attempt(Provider provider, String state, String verifier, Instant expiresAt) implements Serializable {}
    private record Pending(SocialProviderClient.Identity identity, Instant expiresAt) implements Serializable {}
}
