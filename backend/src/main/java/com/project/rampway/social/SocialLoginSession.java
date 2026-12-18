package com.project.rampway.social;

import jakarta.servlet.http.HttpSession;

import java.io.Serializable;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;

/** OAuth 계정 연결 정보와 일회용 로그인 티켓을 HTTP 세션에 보관합니다. */
final class SocialLoginSession {

    private static final String LINK_ATTRIBUTE = SocialLoginSession.class.getName() + ".LINK";
    private static final String LOGIN_ATTRIBUTE = SocialLoginSession.class.getName() + ".LOGIN";
    private static final SecureRandom RANDOM = new SecureRandom();

    private SocialLoginSession() {
    }

    static String startLink(HttpSession session, Long memberId, SocialProvider provider) {
        String ticket = randomTicket();
        synchronized (session) {
            session.setAttribute(LINK_ATTRIBUTE,
                    new Link(ticket, provider, memberId, Instant.now().plus(Duration.ofMinutes(5))));
        }
        return ticket;
    }

    static Optional<Long> useLink(HttpSession session, SocialProvider provider, String ticket) {
        if (session == null) {
            return Optional.empty();
        }
        synchronized (session) {
            if (session.getAttribute(LINK_ATTRIBUTE) instanceof Link link
                    && provider == link.provider() && link.ticket().equals(ticket)
                    && Instant.now().isBefore(link.expiresAt())) {
                session.removeAttribute(LINK_ATTRIBUTE);
                return Optional.of(link.memberId());
            }
        }
        return Optional.empty();
    }

    static String saveLogin(HttpSession session, Long memberId) {
        String ticket = randomTicket();
        synchronized (session) {
            session.setAttribute(LOGIN_ATTRIBUTE, new Login(ticket, memberId, Instant.now().plusSeconds(60)));
        }
        return ticket;
    }

    static Optional<Long> useLogin(HttpSession session, String ticket) {
        if (session == null) {
            return Optional.empty();
        }
        synchronized (session) {
            if (session.getAttribute(LOGIN_ATTRIBUTE) instanceof Login login
                    && login.ticket().equals(ticket) && Instant.now().isBefore(login.expiresAt())) {
                session.removeAttribute(LOGIN_ATTRIBUTE);
                return Optional.of(login.memberId());
            }
        }
        return Optional.empty();
    }

    private static String randomTicket() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private record Link(String ticket, SocialProvider provider, Long memberId, Instant expiresAt)
            implements Serializable {
    }

    private record Login(String ticket, Long memberId, Instant expiresAt) implements Serializable {
    }
}
