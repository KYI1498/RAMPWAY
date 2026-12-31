package com.project.rampway.security;

import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.common.exception.ApiException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.web.filter.OncePerRequestFilter;

// 인증 헤더에서 토큰을 읽고 DB의 활성 세션을 확인한다.
final class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final DefaultBearerTokenResolver bearer = new DefaultBearerTokenResolver();
    private final JwtTokens tokens;
    private final MemberSessions members;
    private final GuestSessions guests;
    private final SecurityErrors errors;
    private final byte[] serviceToken;

    JwtAuthenticationFilter(JwtTokens tokens, MemberSessions members, GuestSessions guests,
                            SecurityErrors errors, String serviceToken) {
        this.tokens = tokens;
        this.members = members;
        this.guests = guests;
        this.errors = errors;
        this.serviceToken = serviceToken.getBytes(StandardCharsets.UTF_8);
        if (!serviceToken.isEmpty() && this.serviceToken.length < 32) {
            throw new IllegalArgumentException("RAMPWAY_AI_TOKEN은 32바이트 이상이어야 합니다.");
        }
    }

    // 갱신·로그아웃은 본문의 리프레시 토큰으로 인증하며 만료된 액세스 토큰에 의존하지 않는다.
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && switch (request.getServletPath()) {
            case "/api/auth/signup", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
                 "/api/auth/email-verify", "/api/auth/email-verify/confirm", "/api/auth/google", "/api/auth/google/signup",
                 "/api/auth/recovery/login-id", "/api/auth/recovery/password", "/api/auth/recovery/password/reset",
                 "/api/auth/guest/challenges", "/api/auth/guest/challenges/verify",
                 "/api/auth/guest/challenges/resend" -> true;
            default -> false;
        };
    }

    // 내부 서비스 자격과 사용자 JWT를 서로 다른 경로에서만 받아들인다.
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            if (request.getServletPath().startsWith("/api/internal/")) {
                authenticateInternal(request);
            } else {
                String raw = bearer.resolve(request);
                if (raw != null) {
                    if (raw.length() > 2048) {
                        throw ApiException.unauthorized();
                    }
                    var jwt = tokens.decode(raw);
                    SessionPrincipal principal = "guest".equals(jwt.getClaimAsString("kind"))
                            ? guests.authenticate(jwt, raw) : members.authenticate(jwt);
                    setPrincipal(principal, "ROLE_" + principal.role().name());
                }
            }
        } catch (ApiException | org.springframework.security.core.AuthenticationException exception) {
            SecurityContextHolder.clearContext();
            errors.unauthorized(request, response);
            return;
        }
        chain.doFilter(request, response);
    }

    // 내부 토큰은 별도 비밀값과 상수 시간 비교를 사용한다.
    private void authenticateInternal(HttpServletRequest request) {
        String presented = request.getHeader("X-Service-Token");
        if (serviceToken.length > 0 && presented != null
                && MessageDigest.isEqual(serviceToken, presented.getBytes(StandardCharsets.UTF_8))) {
            setPrincipal("internal-ai", "AI");
        }
    }

    // 비밀번호, JWT 원문, 서비스 키는 인증 컨텍스트에 담지 않는다.
    private static void setPrincipal(Object principal, String authority) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, List.of(new SimpleGrantedAuthority(authority))));
        SecurityContextHolder.setContext(context);
    }
}
