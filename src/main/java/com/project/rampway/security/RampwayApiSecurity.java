package com.project.rampway.security;

import static org.springframework.http.HttpStatus.UNAUTHORIZED;

import com.project.rampway.members.repository.MemberRepository;

import jakarta.servlet.http.HttpServletResponse;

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
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfigurationSource;

import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

// API 경로별 관리자 역할을 검사하고 미인증·권한 부족 응답을 설정한다.
@Configuration
public class RampwayApiSecurity {

    private static final String VEHICLE_LOAD = "/api/reservation-vehicles/{id}/load";
    private static final String VEHICLE_UNLOAD = "/api/reservation-vehicles/{id}/unload";

    @Bean
    @Order(0)
    SecurityFilterChain rampwayApiFilterChain(
            HttpSecurity http,
            RampwayAccessTokens tokens,
            MemberRepository members,
            com.project.rampway.auth.admin.service.LoginSessionService sessions,
            ObjectMapper json,
            @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource)
            throws Exception {
        // 관리자 전용 경로에만 관리자 토큰 검사를 적용한다.
        var paths = org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher.withDefaults();
        return http.securityMatcher(new org.springframework.security.web.util.matcher.OrRequestMatcher(
                        paths.matcher("/api/admin/**"),
                        paths.matcher("/api/placement-plans/**"),
                        paths.matcher("/api/placement-jobs/**"),
                        paths.matcher("/api/reservation-vehicles/**"),
                        paths.matcher("/api/passengers/{id}/boarding"),
                        paths.matcher("/api/passengers/{id}/alighting"),
                        paths.matcher("/api/passengers/{id}/events"),
                        paths.matcher("/api/voyage-stops/{id}/yard"),
                        paths.matcher("/api/voyage-stops/{id}/scales"),
                        paths.matcher("/api/voyage-stops/{id}/placement-input"),
                        paths.matcher("/api/voyage-stops/{id}/placement-scene"),
                        paths.matcher("/api/voyage-stops/{id}/placement-plans"),
                        paths.matcher("/api/voyage-stops/{id}/placement-jobs")))
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(
                        errors ->
                                errors.authenticationEntryPoint(
                                                (request, response, failure) ->
                                                        writeProblem(
                                                                response,
                                                                json,
                                                                UNAUTHORIZED,
                                                                "AUTHENTICATION_REQUIRED",
                                                                "로그인이 필요합니다."))
                                        .accessDeniedHandler(
                                                (request, response, failure) ->
                                                        writeProblem(
                                                                response,
                                                                json,
                                                                HttpStatus.FORBIDDEN,
                                                                "FORBIDDEN",
                                                                "접근 권한이 없습니다.")))
                .authorizeHttpRequests(
                        auth ->
                                auth.dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ERROR)
                                        .permitAll()
                                        .requestMatchers(HttpMethod.OPTIONS, "/**")
                                        .permitAll()
                                        .requestMatchers(HttpMethod.POST, "/api/admin/auth/login")
                                        .permitAll()
                                        .requestMatchers("/api/admin/auth/session", "/api/admin/auth/logout")
                                        .hasAnyRole(
                                                "FIELD_MANAGER",
                                                "VESSEL_MANAGER",
                                                "ADMIN",
                                                "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST,
                                                "/api/admin/voyage-stops/{stop}/entry/close",
                                                "/api/admin/voyage-stops/{stop}/boarding-replans/retry",
                                                "/api/admin/voyage-stops/{stop}/unloading-confirmations",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/recognition",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/park",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/playback/claim",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/playback/complete")
                                                .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.PUT,"/api/admin/voyage-stops/{stop}/ramp")
                                                .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST,
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/board",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/no-show")
                                                .hasRole("FIELD_MANAGER")
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/boarding-notifications", "/api/admin/boarding-stops",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls")
                                                .hasAnyRole("VESSEL_MANAGER", "FIELD_MANAGER")
                                        .requestMatchers(HttpMethod.POST,
                                                "/api/admin/voyage-stops/{stop}/boarding-calls",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/recall",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/skip")
                                                .hasRole("VESSEL_MANAGER")
                                        .requestMatchers("/api/admin/plate-logs/**")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                                        // 사이트 관리자와 최고관리자는 1:1 문의를 처리한다.
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/inquiries", "/api/admin/inquiries/{id}")
                                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/inquiries/{id}/answer")
                                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.PATCH, "/api/admin/inquiries/{id}/answer")
                                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        // 도서민 심사와 환불은 최고관리자 정책을 유지한다.
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/resident-applications", "/api/admin/resident-applications/**",
                                                "/api/admin/refunds", "/api/admin/refunds/**",
                                                "/api/admin/reports/**").hasRole("SUPER_ADMIN")
                                        // 사이트 관리자는 게시물과 첨부파일만 관리한다.
                                        .requestMatchers(HttpMethod.GET, "/api/admin/notices", "/api/admin/notices/**",
                                                "/api/admin/faqs", "/api/admin/faqs/**", "/api/admin/resources",
                                                "/api/admin/resources/**", "/api/admin/attachments/{id}/download")
                                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/notices", "/api/admin/faqs",
                                                "/api/admin/resources", "/api/admin/attachments").hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.PATCH, "/api/admin/notices/{id}",
                                                "/api/admin/faqs/{id}", "/api/admin/resources/{id}").hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.DELETE, "/api/admin/attachments/{id}",
                                                "/api/admin/notices/{id}", "/api/admin/faqs/{id}",
                                                "/api/admin/resources/{id}").hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST,
                                                "/api/admin/resident-applications/{id}/approve",
                                                "/api/admin/resident-applications/{id}/reject",
                                                "/api/admin/refunds/{id}/execute",
                                                "/api/admin/refunds/{id}/reconcile",
                                                "/api/admin/refunds/{id}/reject").hasRole("SUPER_ADMIN")
                                        .requestMatchers("/api/admin/voyages/{id}/reservations")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                                        .requestMatchers("/api/admin/dashboard/**")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                                        .requestMatchers("/api/admin/onsite-reservations/**")
                                        .hasRole("FIELD_MANAGER")
                                        .requestMatchers(
                                                "/api/admin/voyages/{id}/operations",
                                                "/api/placement-plans/**",
                                                "/api/placement-jobs/**")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/admin/voyages/{id}/passengers",
                                                "/api/passengers/{id}/events",
                                                "/api/reservation-vehicles/{id}/events")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.PATCH,
                                                "/api/passengers/{id}/boarding",
                                                "/api/passengers/{id}/alighting")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.PATCH, VEHICLE_LOAD, VEHICLE_UNLOAD)
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(
                                                "/api/reservation-vehicles/{id}/actual-positions",
                                                "/api/admin/voyages/{id}/occupancy")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers("/api/reservation-vehicles/**")
                                        .hasRole("FIELD_MANAGER")
                                        .requestMatchers(
                                                "/api/voyage-stops/{id}/yard",
                                                "/api/voyage-stops/{id}/scales")
                                        .hasAnyRole("FIELD_MANAGER", "SUPER_ADMIN")
                                        .requestMatchers(
                                                HttpMethod.PATCH,
                                                "/api/admin/voyage-stops/{id}/deadlines")
                                        .hasRole("SUPER_ADMIN")
                                        .requestMatchers("/api/voyage-stops/**")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/admin/vessels/**",
                                                "/api/admin/ports/**",
                                                "/api/admin/voyages/**",
                                                "/api/admin/vehicle-models/**",
                                                "/api/admin/fares/**")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                                        .requestMatchers(
                                                "/api/admin/vessels/**",
                                                "/api/admin/ports/**",
                                                "/api/admin/voyages/**",
                                                "/api/admin/vehicle-models/**",
                                                "/api/admin/fares/**",
                                                "/api/admin/**",
                                                "/api/admin/notices/**",
                                                "/api/admin/faqs/**",
                                                "/api/admin/resources/**",
                                                "/api/admin/attachments/**")
                                        .hasRole("SUPER_ADMIN")
                                        .anyRequest()
                                        .denyAll())
                .addFilterBefore(
                        new RampwayAccessFilter(tokens, members, sessions),
                        UsernamePasswordAuthenticationFilter.class)
                .build();
    }

    private static void writeProblem(
            HttpServletResponse response,
            ObjectMapper json,
            HttpStatus status,
            String code,
            String detail)
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
        response.getOutputStream()
                .write(
                        json.writeValueAsBytes(
                                Map.of(
                                        "type",
                                        "about:blank",
                                        "title",
                                        status.getReasonPhrase(),
                                        "status",
                                        status.value(),
                                        "detail",
                                        detail,
                                        "code",
                                        code,
                                        "errors",
                                        List.of())));
    }
}
