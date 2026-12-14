package com.project.rampway.security;

import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/** API 경로별 인증 방식과 관리자 권한을 설정합니다. */
@Configuration
public class RampwayApiSecurity {

    private static final String VEHICLE_LOAD = "/api/reservation-vehicles/{id}/load";
    private static final String VEHICLE_UNLOAD = "/api/reservation-vehicles/{id}/unload";

    @Bean
    @Order(0)
    SecurityFilterChain rampwayApiFilterChain(HttpSecurity http, RampwayAccessTokens tokens,
                                           RampwayMemberRepository members, ObjectMapper json,
                                           @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource)
            throws Exception {
        return http
                .securityMatcher("/api/auth/**", "/api/rampway/**", "/api/admin/**", VEHICLE_LOAD, VEHICLE_UNLOAD,
                        "/api/vessels/**", "/api/ports/**", "/api/voyages/**", "/api/voyage-stops/**",
                        "/api/placement-plans/**", "/api/placement-jobs/**", "/api/guest/**",
                        "/api/reservations/**", "/api/payments/**", "/api/refunds/**")
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .defaultAuthenticationEntryPointFor((request, response, failure) ->
                                writeProblem(response, json, UNAUTHORIZED, "AUTHENTICATION_REQUIRED"),
                                request -> isOperationsRequest(request.getRequestURI().substring(request.getContextPath().length())))
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(UNAUTHORIZED), request -> true)
                        .defaultAccessDeniedHandlerFor((request, response, failure) ->
                                writeProblem(response, json, HttpStatus.FORBIDDEN, "FORBIDDEN"),
                                request -> isOperationsRequest(request.getRequestURI().substring(request.getContextPath().length()))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/login",
                                "/api/auth/social/exchange",
                                "/api/auth/recovery/login-id",
                                "/api/auth/recovery/password",
                                "/api/auth/recovery/password/reset",
                                "/api/auth/signup").permitAll()
                        // These controllers authenticate the reservation-scoped guest token themselves.
                        .requestMatchers(HttpMethod.POST, "/api/auth/guest/challenges", "/api/auth/guest/challenges/resend",
                                "/api/auth/guest/challenges/verify", "/api/guest/verification-challenges",
                                "/api/guest/verification-challenges/{id}/verify", "/api/reservations/quote", "/api/reservations",
                                "/api/reservations/{id}/payments", "/api/reservations/{id}/cancel",
                                "/api/payments/{id}/confirm").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/guest/session", "/api/guest/reservations/me",
                                "/api/reservations/{id}", "/api/reservations/{id}/passengers", "/api/reservations/{id}/vehicles",
                                "/api/payments/{id}", "/api/payments/{id}/refunds", "/api/refunds/{id}").permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/auth/guest/session").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyages/{id}/reservations")
                                .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.PATCH, VEHICLE_LOAD, VEHICLE_UNLOAD).hasRole("VESSEL_MANAGER")
                        .requestMatchers(VEHICLE_LOAD, VEHICLE_UNLOAD).denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/dashboard/summary")
                                .hasAnyRole("SUPER_ADMIN", "FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers("/api/admin/voyages/{id}/operations", "/api/placement-plans/**",
                                "/api/placement-jobs/**", "/api/voyage-stops/**").hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/vessels/{id}/decks/**").hasAnyRole("VESSEL_MANAGER", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/vessels", "/api/vessels/{id}", "/api/ports", "/api/ports/{id}",
                                "/api/voyages", "/api/voyages/{id}", "/api/voyages/{id}/stops", "/api/voyages/{id}/segments").permitAll()
                        .requestMatchers("/api/vessels/**", "/api/ports/**", "/api/voyages/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/admin/**").hasRole("SUPER_ADMIN")
                        .anyRequest().authenticated())
                .addFilterBefore(new RampwayAccessFilter(tokens, members), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
    private static boolean isOperationsRequest(String path) {
        return path.startsWith("/api/admin/") || path.startsWith("/api/reservation-vehicles/")
                || path.startsWith("/api/placement-") || path.startsWith("/api/voyage-stops/")
                || path.startsWith("/api/vessels") || path.startsWith("/api/ports") || path.startsWith("/api/voyages");
    }

    private static void writeProblem(HttpServletResponse response, ObjectMapper json, HttpStatus status, String code)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(Map.of(
                "type", "about:blank", "title", status.getReasonPhrase(), "status", status.value(),
                "detail", status.getReasonPhrase(), "code", code, "errors", List.of())));
    }
}
