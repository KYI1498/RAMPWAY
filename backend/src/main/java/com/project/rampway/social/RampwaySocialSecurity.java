package com.project.rampway.social;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.util.Arrays;
import java.util.Optional;

/** Rampway 전용 OAuth 로그인 경로와 콜백 처리를 설정합니다. */
@Configuration
class RampwaySocialSecurity {

    @Bean
    @Order(-1)
    SecurityFilterChain rampwaySocialFilterChain(HttpSecurity http, ClientRegistrationRepository existing,
                                                SocialLoginService login,
                                                @Value("${app.frontend-url}") String frontend,
                                                @Value("${rampway.social.public-url:${app.frontend-url}}")
                                                String publicUrl) throws Exception {
        var registrations = new InMemoryClientRegistrationRepository(Arrays.stream(SocialProvider.values())
                .map(SocialProvider::registrationId)
                .map(existing::findByRegistrationId)
                .map(client -> ClientRegistration.withClientRegistration(client)
                        .redirectUri(publicUrl + SocialAuthorizationRequests.CALLBACK + "/{registrationId}")
                        .build())
                .toList());
        var requests = new SocialAuthorizationRequests(registrations);

        return http
                .securityMatcher(SocialAuthorizationRequests.START + "/**", SocialAuthorizationRequests.CALLBACK + "/**")
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.IF_REQUIRED))
                .requestCache(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .oauth2Login(oauth -> oauth
                        .clientRegistrationRepository(registrations)
                        .authorizedClientRepository(new UnstoredAuthorizedClients())
                        .loginPage(frontend + "/login")
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(requests)
                                .authorizationRequestRepository(requests))
                        .redirectionEndpoint(endpoint -> endpoint.baseUri(SocialAuthorizationRequests.CALLBACK + "/*"))
                        .failureHandler((request, response, error) ->
                                response.sendRedirect(frontend + "/login#social-error=failed"))
                        .successHandler((request, response, authentication) -> {
                            var oauthToken = (OAuth2AuthenticationToken) authentication;
                            var provider = SocialProvider.parse(oauthToken.getAuthorizedClientRegistrationId());
                            Long linkingMember = SocialAuthorizationRequests.linkingMember(request);
                            Optional<Long> member;
                            try {
                                String subject = provider.subject(oauthToken);
                                member = linkingMember == null ? login.findMember(provider, subject)
                                        : login.link(linkingMember, provider, subject);
                            } catch (IllegalArgumentException | DataIntegrityViolationException exception) {
                                response.sendRedirect(frontend + "/login#social-error=failed");
                                return;
                            }
                            if (member.isEmpty()) {
                                response.sendRedirect(frontend + "/login#social-error="
                                        + (linkingMember == null ? "not-linked" : "link-conflict"));
                                return;
                            }
                            String ticket = SocialLoginSession.saveLogin(request.getSession(), member.get());
                            response.sendRedirect(frontend + "/login#social-ticket=" + ticket);
                        }))
                .build();
    }

    // Rampway uses the provider token during identity verification only.
    private static final class UnstoredAuthorizedClients implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(
                String id, Authentication principal, HttpServletRequest request) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
        }

        @Override
        public void removeAuthorizedClient(String id, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {
        }
    }
}
