package com.project.rampway.security;

<<<<<<< HEAD
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

import com.project.rampway.members.repository.MemberRepository;

import jakarta.servlet.http.HttpServletResponse;

=======
import com.project.rampway.member.repository.RampwayMemberRepository;
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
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
<<<<<<< HEAD

=======
import jakarta.servlet.http.HttpServletResponse;
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.List;
import java.util.Map;

<<<<<<< HEAD
// API 경로별 관리자 역할을 검사하고 미인증·권한 부족 응답을 설정한다.
=======
import static org.springframework.http.HttpStatus.UNAUTHORIZED;

/** API 경로별 인증 방식과 관리자 권한을 설정합니다. */
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
@Configuration
public class RampwayApiSecurity {

    private static final String VEHICLE_LOAD = "/api/reservation-vehicles/{id}/load";
    private static final String VEHICLE_UNLOAD = "/api/reservation-vehicles/{id}/unload";

    @Bean
    @Order(0)
<<<<<<< HEAD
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
=======
    SecurityFilterChain rampwayApiFilterChain(HttpSecurity http, RampwayAccessTokens tokens,
                                           RampwayMemberRepository members, ObjectMapper json,
                                           @Qualifier("corsConfigurationSource") CorsConfigurationSource corsConfigurationSource)
            throws Exception {
        return http
                .securityMatcher("/api/auth/**", "/api/rampway/**", "/api/admin/**", VEHICLE_LOAD, VEHICLE_UNLOAD,
                        "/api/vessels/**", "/api/ports/**", "/api/voyages/**", "/api/voyage-stops/**",
                        "/api/placement-plans/**", "/api/placement-jobs/**", "/api/guest/**",
                        "/api/vehicle-models/**", "/api/fares/**", "/api/cameras/**", "/api/passengers/**", "/api/reservation-vehicles/**",
                        "/api/reservations/**", "/api/payments/**", "/api/refunds/**",
                        "/api/notices/**", "/api/faqs/**", "/api/resources/**", "/api/attachments/**", "/api/inquiries")
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
<<<<<<< HEAD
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
                                        .requestMatchers("/api/admin/plate-logs/**")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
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
=======
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, failure) ->
                                writeProblem(response, json, UNAUTHORIZED, "AUTHENTICATION_REQUIRED", "로그인이 필요합니다."))
                        .accessDeniedHandler((request, response, failure) ->
                                writeProblem(response, json, HttpStatus.FORBIDDEN, "FORBIDDEN", "접근 권한이 없습니다.")))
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
                                "/api/reservations/{id}/cancellation-requests",
                                "/api/payments/{id}/confirm", "/api/payments/{id}/refunds").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/guest/session", "/api/guest/reservations/me",
                                "/api/reservations/{id}", "/api/reservations/{id}/passengers", "/api/reservations/{id}/vehicles",
                                "/api/payments/{id}", "/api/payments/{id}/refunds", "/api/refunds/{id}").permitAll()
                        .requestMatchers(HttpMethod.DELETE, "/api/auth/guest/session").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyages/{id}/reservations")
                                .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.PATCH, VEHICLE_LOAD, VEHICLE_UNLOAD).hasRole("VESSEL_MANAGER")
                        .requestMatchers(VEHICLE_LOAD, VEHICLE_UNLOAD).denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/dashboard/summary")
                                .hasAnyRole("ADMIN", "SUPER_ADMIN", "FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyages/{id}/occupancy").hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.PATCH, "/api/voyage-stops/{id}/deadlines").hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyages/{id}/passengers")
                                .hasAnyRole("VESSEL_MANAGER", "FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/passengers/{id}/events", "/api/reservation-vehicles/{id}/events")
                                .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/reservation-vehicles/{id}/actual-positions").hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.PATCH, "/api/passengers/{id}/boarding",
                                "/api/passengers/{id}/alighting").hasAnyRole("VESSEL_MANAGER", "FIELD_MANAGER")
                        .requestMatchers(HttpMethod.PATCH, "/api/reservation-vehicles/{id}/check-in",
                                "/api/reservation-vehicles/{id}/weight", "/api/reservation-vehicles/{id}/yard-space")
                                .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/reservation-vehicles/{id}/yard-entry",
                                "/api/reservation-vehicles/{id}/yard-exit", "/api/reservation-vehicles/{id}/reentry",
                                "/api/reservation-vehicles/{id}/scale-assignment", "/api/reservation-vehicles/{id}/scale-release")
                                .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/voyage-stops/{id}/yard").hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.POST, "/api/reservation-vehicles/{id}/actual-positions").hasRole("VESSEL_MANAGER")
                        .requestMatchers("/api/passengers/**", "/api/reservation-vehicles/**").denyAll()
                        .requestMatchers("/api/admin/voyages/{id}/operations", "/api/placement-plans/**",
                                "/api/placement-jobs/**", "/api/voyage-stops/**").hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/vessels/{id}/decks/**").hasAnyRole("VESSEL_MANAGER", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/vessels", "/api/vessels/{id}", "/api/ports", "/api/ports/{id}",
                                "/api/voyages", "/api/voyages/{id}", "/api/voyages/{id}/stops", "/api/voyages/{id}/segments").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/vehicle-models", "/api/vehicle-models/{id}",
                                "/api/fares", "/api/fares/{id}").permitAll()
                        .requestMatchers("/api/vessels/**", "/api/ports/**", "/api/voyages/**",
                                "/api/vehicle-models/**", "/api/fares/**").hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PATCH, "/api/cameras/{cameraId}/settings").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/cameras/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/admin/members").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/reservations", "/api/admin/reservations/{id}")
                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/members/{id}", "/api/admin/members/{id}/reservations",
                                "/api/admin/members/{id}/inquiries", "/api/admin/refunds/pending",
                                "/api/admin/cancellation-requests").hasRole("ADMIN")
                        .requestMatchers("/api/admin/inquiries", "/api/admin/inquiries/**").hasRole("ADMIN")
                        .requestMatchers("/api/admin/notifications", "/api/admin/notifications/**")
                                .hasAnyRole("ADMIN", "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/inquiries").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/notices", "/api/notices/{id}", "/api/faqs", "/api/faqs/{id}",
                                "/api/resources", "/api/resources/{id}", "/api/attachments/{id}/download").permitAll()
                        .requestMatchers("/api/notices/**", "/api/faqs/**", "/api/resources/**", "/api/attachments/**")
                                .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers("/api/admin/**").hasRole("SUPER_ADMIN")
                        .anyRequest().authenticated())
                .addFilterBefore(new RampwayAccessFilter(tokens, members), UsernamePasswordAuthenticationFilter.class)
                .build();
    }
    private static void writeProblem(HttpServletResponse response, ObjectMapper json, HttpStatus status, String code, String detail)
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
            throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader("Cache-Control", "no-store");
<<<<<<< HEAD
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
=======
        response.getOutputStream().write(json.writeValueAsBytes(Map.of(
                "type", "about:blank", "title", status.getReasonPhrase(), "status", status.value(),
                "detail", detail, "code", code, "errors", List.of())));
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
    }
}
