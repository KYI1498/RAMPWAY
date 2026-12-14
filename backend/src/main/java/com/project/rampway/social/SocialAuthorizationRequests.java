package com.project.rampway.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.net.URI;

/** OAuth 요청을 저장하고 계정 연결에 필요한 정보를 콜백으로 전달합니다. */
final class SocialAuthorizationRequests implements OAuth2AuthorizationRequestResolver,
        AuthorizationRequestRepository<OAuth2AuthorizationRequest> {

    static final String START = "/oauth2/rampway/authorization";
    static final String CALLBACK = "/login/oauth2/code/rampway";
    private static final String LINK_MEMBER = SocialAuthorizationRequests.class.getName() + ".LINK_MEMBER";
    private static final String SAVED_REQUEST = SocialAuthorizationRequests.class.getName() + ".AUTHORIZATION";

    private final DefaultOAuth2AuthorizationRequestResolver resolver;

    SocialAuthorizationRequests(ClientRegistrationRepository registrations) {
        resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, START);
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
        return bindLink(request, resolver.resolve(request));
    }

    @Override
    public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registrationId) {
        return bindLink(request, resolver.resolve(request, registrationId));
    }

    private OAuth2AuthorizationRequest bindLink(HttpServletRequest request, OAuth2AuthorizationRequest authorization) {
        String ticket = request.getParameter("link");
        if (authorization == null || ticket == null) {
            return authorization;
        }

        SocialProvider provider = SocialProvider.parse(authorization.getAttribute("registration_id"));
        Long memberId = SocialLoginSession.useLink(request.getSession(false), provider, ticket)
                .orElseThrow(() -> new OAuth2AuthenticationException(new OAuth2Error("invalid_link_ticket")));
        return OAuth2AuthorizationRequest.from(authorization)
                .attributes(attributes -> attributes.put(LINK_MEMBER, memberId))
                .build();
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null && session.getAttribute(SAVED_REQUEST) instanceof OAuth2AuthorizationRequest saved
                && saved.getState().equals(request.getParameter("state"))
                && URI.create(saved.getRedirectUri()).getPath().equals(request.getRequestURI())) {
            return saved;
        }
        return null;
    }

    @Override
    public void saveAuthorizationRequest(OAuth2AuthorizationRequest authorization, HttpServletRequest request,
                                         HttpServletResponse response) {
        if (authorization == null) {
            removeAuthorizationRequest(request, response);
        } else {
            request.getSession().setAttribute(SAVED_REQUEST, authorization);
        }
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request,
                                                                   HttpServletResponse response) {
        var session = request.getSession(false);
        if (session != null) {
            synchronized (session) {
                OAuth2AuthorizationRequest authorization = loadAuthorizationRequest(request);
                if (authorization != null) {
                    session.removeAttribute(SAVED_REQUEST);
                    request.setAttribute(LINK_MEMBER, authorization.getAttribute(LINK_MEMBER));
                }
                return authorization;
            }
        }
        return null;
    }

    static Long linkingMember(HttpServletRequest request) {
        return (Long) request.getAttribute(LINK_MEMBER);
    }
}
