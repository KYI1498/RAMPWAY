package com.project.rampway.security;

import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.members.repository.MemberRepository;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import static org.springframework.http.HttpStatus.UNAUTHORIZED;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Configuration
@EnableAsync
@EnableMethodSecurity
public class SecurityConfig {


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
                        paths.matcher("/api/voyage-stops/{id}/whitelist-space"),
                        paths.matcher("/api/voyage-stops/{id}/placement-input"),
                        paths.matcher("/api/voyage-stops/{id}/placement-scene"),
                        paths.matcher("/api/voyage-stops/{id}/placement-demo"),
                        paths.matcher("/api/voyage-stops/{id}/placement-plans"),
                        paths.matcher("/api/voyage-stops/{id}/placement-diagnostics"),
                        paths.matcher("/api/voyage-stops/{id}/placement-generation"),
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


                                        .requestMatchers(HttpMethod.POST, "/api/admin/voyage-stops/{stop}/ramp/{action}")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/voyage-stops/{stop}/ramp/demo/{action}")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers("/api/admin/voyage-stops/{stop}/demo-boarding-calls")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers("/api/admin/voyage-stops/{stop}/boarding-calls",
                                                "/api/admin/voyage-stops/{stop}/boarding-calls/{action}")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.GET, "/api/admin/boarding-alerts")
                                        .hasRole("FIELD_MANAGER")
                                        .requestMatchers(HttpMethod.GET, "/api/admin/field-operation-context")
                                        .hasRole("FIELD_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/field-operation-context/{stop}")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/boarding-updates",
                                                "/api/admin/voyage-stops/{stop}/boarding-updates")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/voyage-stops/{stop}/boarding-calls/{vehicle}/confirm")
                                        .hasRole("FIELD_MANAGER")
                                        .requestMatchers(HttpMethod.PATCH, "/api/admin/reservation-vehicles/{id}/no-show")
                                        .hasRole("FIELD_MANAGER")

                                        .requestMatchers("/api/admin/plate-logs/**")
                                        .hasAnyRole(
                                                "FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                                        // 사이트 관리자와 최고관리자는 1:1 문의를 처리한다.
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/inquiries", "/api/admin/inquiries/categories", "/api/admin/inquiries/{id}")
                                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/inquiries/{id}/answer")
                                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.PATCH, "/api/admin/inquiries/{id}/answer")
                                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                                        // 현장 예약은 별도 API에서 활성 기항지 배정을 검사한다.
                                        .requestMatchers(HttpMethod.GET, "/api/admin/field-reservations", "/api/admin/field-reservations/{id}")
                                        .hasRole("FIELD_MANAGER")
                                        // 공통 경로는 현장 배정 범위를 서비스에서 검사하고 최고 관리자는 전체 조회한다.
                                        .requestMatchers(HttpMethod.GET,
                                                "/api/admin/reservations", "/api/admin/reservations/{id}")
                                        .hasAnyRole("FIELD_MANAGER", "SUPER_ADMIN")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/reservations/{id}/cancel")
                                        .hasAnyRole("FIELD_MANAGER", "SUPER_ADMIN")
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
                                        .requestMatchers("/api/admin/onsite-reservations/**", "/api/admin/vehicle-reservations/**")
                                        // 역할 허용은 진입 조건이며 기항지/선박 범위는 예약·결제 서비스에서 재검사한다.
                                        .hasAnyRole("ADMIN", "SUPER_ADMIN", "FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers("/api/admin/voyages/{id}/demo-history-reset")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(
                                                "/api/admin/voyages/{id}/operations",
                                                "/api/admin/voyages/{id}/demo-reset",
                                                "/api/placement-plans/**",
                                                "/api/placement-jobs/**")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.GET,
                                                "/api/admin/voyages/{id}/passengers",
                                                "/api/passengers/{id}/events",
                                                "/api/reservation-vehicles/{id}/events")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/passenger-batches/{operation}")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/vehicle-batches/LOAD")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.POST, "/api/admin/vehicle-batches/{operation}")
                                        .hasRole("VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.PATCH,
                                                "/api/passengers/{id}/boarding",
                                                "/api/passengers/{id}/alighting")
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(
                                                HttpMethod.PATCH, VEHICLE_LOAD)
                                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                                        .requestMatchers(HttpMethod.PATCH, VEHICLE_UNLOAD)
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


    // 일반 API는 Bearer로 인증하고 소셜 로그인에서만 별도 임시 세션을 사용한다.
    @Bean
    @Order(1)
    SecurityFilterChain securityFilterChain(HttpSecurity http, JwtTokens tokens, MemberSessions members,
                                            GuestSessions guests, SecurityErrors errors, AccessScopes scopes,
                                            @Qualifier("corsConfigurationSource") CorsConfigurationSource cors,
                                            @Value("${RAMPWAY_AI_TOKEN:}") String aiToken) throws Exception {
        var authenticationFilter = new JwtAuthenticationFilter(tokens, members, guests, errors, aiToken);
        http.cors(config -> config.configurationSource(cors))
                .csrf(config -> config.disable())
                .requestCache(config -> config.disable())
                .sessionManagement(config -> config.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(config -> config.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                .addFilterBefore(authenticationFilter, UsernamePasswordAuthenticationFilter.class)
                .authorizeHttpRequests(config -> config
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // 로그인 전에도 고객 화면 버튼 문구를 받아올 수 있다.
                        .requestMatchers(HttpMethod.GET, "/api/public/messages").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/guidance/voyages/{id}/vehicle-decks",
                                "/api/guidance/voyage-stops/{stop}/boarding-call",
                                "/api/guidance/voyage-stops/{stop}/boarding-notice",
                                "/api/guidance/voyage-stops/{stop}/placement-notice",
                                "/api/guidance/voyage-stops/{stop}/operation-notices",
                                "/api/guidance/voyage-stops/{stop}/alighting-plan",
                                "/api/guidance/voyage-stops/{stop}/demo-boarding-call").permitAll()
                        // 일반 가입의 코드 발송과 Google 공개 인증 경로다.
                        .requestMatchers(HttpMethod.GET, "/api/auth/availability").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/email-verify",
                                "/api/auth/email-verify/confirm", "/api/auth/google", "/api/auth/google/signup").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/google/link").hasRole("USER")
                        .requestMatchers(HttpMethod.GET, "/api/auth/social/{provider}/authorize",
                                "/api/auth/social/{provider}/callback").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/social/session").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/social/link").hasRole("USER")
                        // 로그인 세션이 없는 사용자의 계정 복구 요청을 허용한다.
                        .requestMatchers(HttpMethod.POST, "/api/auth/recovery/login-id",
                                "/api/auth/recovery/password", "/api/auth/recovery/password/reset").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/signup",
                                "/api/auth/login",
                                "/api/reservations/quote",
                                "/api/booking/vehicle-lookup",
                                "/api/guidance/vehicle-deck",
                                "/api/auth/refresh",
                                "/api/auth/logout",
                                "/api/auth/guest/challenges",
                                "/api/auth/guest/challenges/verify",
                                "/api/auth/guest/challenges/resend",
                                "/api/reservations/availability")
                        .permitAll()
                        // 미리보기는 익명 일반 공간 조회도 허용하며 관리자 토큰은 거절한다.
                        .requestMatchers(HttpMethod.POST, "/api/reservations/placement-preview",
                                "/api/reservations/placement-preview/batch")
                        .access((authentication, context) -> new AuthorizationDecision(
                                scopes.bookingPreview(authentication.get())))
                        // 로그인한 일반 회원에게 본인 정보와 활동 목록 조회를 허용한다.
                        .requestMatchers(HttpMethod.GET,
                                "/api/members/me",
                                "/api/members/me/vehicles",
                                "/api/reservations",
                                "/api/members/me/consents",
                                "/api/members/me/refunds",
                                "/api/members/me/resident-verification",
                                "/api/members/me/inquiries",
                                "/api/members/me/inquiries/{id}",
                                "/api/members/me/notifications",
                                "/api/members/me/notifications/unread-count")
                        .hasRole("USER")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/members/me",
                                "/api/members/me/password",
                                "/api/members/me/vehicles/{id}",
                                "/api/members/me/notifications/{id}/read",
                                "/api/members/me/notifications/read-all")
                        .hasRole("USER")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/members/me",
                                "/api/members/me/vehicles/{id}")
                        .hasRole("USER")
                        .requestMatchers(HttpMethod.GET,
                                "/api/admin/dashboard/summary", "/api/admin/dashboard/voyages")
                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyages/{id}/occupancy")
                        .hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET,
                                "/api/admin/members")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/admin/members/{id}/status",
                                "/api/vessels/{id}",
                                "/api/ports/{id}",
                                "/api/voyages/{id}",
                                "/api/vehicle-models/{id}",
                                "/api/fares/{id}",
                                "/api/vessels/{vesselId}/decks/{id}",
                                "/api/admin/members/{id}/role",
                                "/api/voyage-stops/{id}/deadlines",
                                "/api/cameras/{cameraId}/settings")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/vessels",
                                "/api/vessels/{id}",
                                "/api/ports",
                                "/api/ports/{id}",
                                "/api/voyages",
                                "/api/voyages/status",
                                "/api/voyages/timetables",
                                "/api/voyages/timetables/reference",
                                "/api/voyages/{id}",
                                "/api/vehicle-models",
                                "/api/vehicle-models/{id}",
                                "/api/fares",
                                "/api/fares/{id}",
                                "/api/voyages/{id}/stops",
                                "/api/voyages/{id}/segments",
                                "/api/voyages/{id}/availability",
                                "/api/notices",
                                "/api/notices/{id}",
                                "/api/faqs",
                                "/api/faqs/{id}",
                                "/api/resources",
                                "/api/resources/{id}",
                                "/api/attachments/{id}/download")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/vessels",
                                "/api/ports",
                                "/api/voyages",
                                "/api/vehicle-models",
                                "/api/fares",
                                "/api/vessels/{vesselId}/decks",
                                "/api/admin/refunds/{id}/process",
                                "/api/admin/vessel-assignments",
                                "/api/admin/stop-assignments")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/vessels/{vesselId}/decks",
                                "/api/vessels/{vesselId}/decks/{id}",
                                "/api/voyage-stops/{id}/placement-input",
                                "/api/voyage-stops/{id}/placement-scene",
                                "/api/voyage-stops/{id}/whitelist-space",
                                "/api/voyage-stops/{id}/placement-plans",
                                "/api/voyage-stops/{id}/placement-generation",
                                "/api/placement-plans/{id}",
                                "/api/placement-jobs/{id}",
                                "/api/placement-jobs/{id}/progress",
                                "/api/placement-jobs/{id}/result",
                                "/api/placement-plans/{id}/unplaced-vehicles",
                                "/api/reservation-vehicles/{id}/actual-positions")
                        .hasRole("VESSEL_MANAGER")
                        // 이메일 변경 인증번호 요청과 검증은 회원 로그인 세션만 허용한다.
                        .requestMatchers(HttpMethod.POST,
                                "/api/members/me/resident-verification",
                                "/api/members/me/resident-verification/{applicationId}/evidence",
                                "/api/members/me/email-change",
                                "/api/members/me/email-change/confirm",
                                "/api/members/me/vehicles",
                                "/api/members/me/inquiries")
                        .hasRole("USER")
                        .requestMatchers(HttpMethod.PUT,
                                "/api/voyages/{id}/stops",
                                "/api/voyages/{id}/segments")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.POST,
                                "/api/reservations",
                                "/api/reservations/round-trip",
                                "/api/reservations/{id}/cancel",
                                "/api/reservations/orders/{orderNumber}/cancel",
                                "/api/reservations/orders/{orderNumber}/changes/schedule",
                                "/api/reservations/orders/{orderNumber}/changes/schedule/priced",
                                "/api/reservations/orders/{orderNumber}/legs/{id}/changes/schedule/vehicle/preview",
                                "/api/reservations/orders/{orderNumber}/legs/{id}/cancel",
                                "/api/reservations/{id}/payments",
                                "/api/payments/{id}/confirm",
                                "/api/payments/{id}/refunds",
                                "/api/reservations/{id}/changes",
                                "/api/reservations/{id}/changes/schedule",
                                "/api/reservations/{id}/changes/schedule/priced",
                                "/api/reservations/{id}/changes/schedule/vehicle",
                                "/api/reservations/{id}/changes/schedule/vehicle/preview",
                                "/api/reservations/{id}/changes/vehicle/preview",
                                "/api/reservations/{id}/changes/vehicle",
                                "/api/reservations/{id}/changes/passenger-reduction",
                                "/api/reservations/{id}/additional-payments")
                        .access((authentication, context) -> new AuthorizationDecision(scopes.customer(authentication.get(), context.getRequest())))
                        .requestMatchers(HttpMethod.GET,
                                "/api/reservations/{id}",
                                "/api/reservations/orders/{orderNumber}",
                                "/api/reservations/{id}/passengers",
                                "/api/reservations/{id}/vehicles",
                                "/api/payments/{id}",
                                "/api/payments/{id}/refunds",
                                "/api/refunds/{id}")
                        .access((authentication, context) -> new AuthorizationDecision(scopes.customer(authentication.get(), context.getRequest())))




                        .requestMatchers(HttpMethod.GET,
                                "/api/admin/voyages/{id}/reservations",
                                "/api/admin/plate-logs",
                                "/api/admin/plate-logs/{id}",
                                "/api/admin/plate-logs/statistics",
                                "/api/admin/plate-logs/{id}/image",
                                "/api/admin/plate-logs/{id}/crop",
                                "/api/cameras/{cameraId}/status",
                                "/api/cameras/{cameraId}/stream",
                                "/api/reservation-vehicles/{id}/events",
                                "/api/passengers/{id}/events",
                                "/api/cameras",
                                "/api/admin/plate-logs/events")
                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/passengers/{id}/boarding",
                                "/api/passengers/{id}/alighting")
                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.POST,
                                "/api/internal/vehicles/match",
                                "/api/internal/plate-logs")
                        .hasAuthority("AI")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/reservation-vehicles/{id}/check-in",
                                "/api/reservation-vehicles/{id}/weight",
                                "/api/admin/plate-logs/{id}/correction",
                                "/api/admin/plate-logs/{id}/match",
                                "/api/reservation-vehicles/{id}/yard-space")
                        .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/reservation-vehicles/{id}/load",
                                "/api/reservation-vehicles/{id}/unload",
                                "/api/reservation-vehicles/{id}/no-show",
                                "/api/placement-plans/{id}/placements")
                        .hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.GET,
                                "/api/internal/voyage-stops/{id}/placement-input")
                        .hasAuthority("AI")
                        .requestMatchers(HttpMethod.POST,
                                "/api/placement-plans",
                                "/api/placement-plans/{id}/revisions",
                                "/api/placement-plans/{id}/validated-revisions",
                                "/api/placement-plans/{id}/approve",
                                "/api/placement-plans/{id}/reject",
                                "/api/reservation-vehicles/{id}/actual-positions",
                                "/api/voyage-stops/{id}/placement-jobs",
                                "/api/voyage-stops/{id}/placement-generation",
                                "/api/voyage-stops/{id}/placement-demo",
                                "/api/voyage-stops/{id}/placement-diagnostics",
                                "/api/placement-plans/{id}/validate",
                                "/api/placement-jobs/{id}/cancel")
                        .hasRole("VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.POST,
                                "/api/notices",
                                "/api/faqs",
                                "/api/resources",
                                "/api/attachments")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.PATCH,
                                "/api/notices/{id}",
                                "/api/faqs/{id}",
                                "/api/resources/{id}")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/notices/{id}",
                                "/api/faqs/{id}",
                                "/api/resources/{id}",
                                "/api/attachments/{id}")
                        .hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .requestMatchers(HttpMethod.GET,
                                "/api/auth/guest/session")
                        .hasRole("GUEST")
                        // 생성용 세션은 기존 예약을 조회할 수 없다.
                        .requestMatchers(HttpMethod.POST, "/api/guest/reservations/lookup").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/guest/reservations/me")
                        .access((authentication, context) -> new AuthorizationDecision(
                                authentication.get().getPrincipal() instanceof SessionPrincipal actor
                                        && actor.role() == Role.GUEST && actor.reservationId() != null
                                        && "MANAGE".equals(actor.guestPurpose())))
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/auth/guest/session")
                        .hasRole("GUEST")
                        .requestMatchers(HttpMethod.POST,
                                "/api/cameras/{cameraId}/on",
                                "/api/cameras/{cameraId}/off",
                                "/api/cameras/{cameraId}/recognition/start",
                                "/api/cameras/{cameraId}/recognition/stop")
                        .hasAnyRole("FIELD_MANAGER", "VESSEL_MANAGER")
                        .requestMatchers(HttpMethod.POST,
                                "/api/reservation-vehicles/{id}/yard-entry",
                                "/api/admin/plate-logs/ai-import",
                                "/api/reservation-vehicles/{id}/yard-exit",
                                "/api/reservation-vehicles/{id}/reentry",
                                "/api/reservation-vehicles/{id}/scale-assignment",
                                "/api/admin/reservations",
                                "/api/reservations/{id}/resident-verification",
                                "/api/reservation-vehicles/{id}/scale-release",
                                "/api/admin/plate-logs/{id}/retry",
                                "/api/reservation-vehicles/{id}/barrier")
                        .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET,
                                "/api/admin/vessel-assignments",
                                "/api/admin/stop-assignments",
                                "/api/admin/access-audits")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/admin/vessel-assignments/{id}",
                                "/api/admin/stop-assignments/{id}")
                        .hasRole("SUPER_ADMIN")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/reservations/{id}/resident-verification")
                        .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET,
                                "/api/voyage-stops/{id}/yard")
                        .hasRole("FIELD_MANAGER")
                        .anyRequest().denyAll());
        return http.build();
    }

    // 환경변수의 명시적 프런트 출처에만 브라우저 호출을 허용한다.
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${rampway.security.cors-origins}") String origins) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(Arrays.stream(origins.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList());
        config.setAllowedMethods(List.of("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        // 관리자 클라이언트의 기존 요청 헤더도 공통 CORS 설정에서 허용한다.
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Idempotency-Key", "X-Requested-With"));
        config.setExposedHeaders(List.of("Content-Disposition"));
        config.setAllowCredentials(false);
        config.setMaxAge(1800L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }

    // 저장된 BCrypt 비밀번호 검증에 사용한다.
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // 메일 큐에 상한을 두고 SMTP 지연이 HTTP 요청을 점유하지 않게 한다.
    @Bean("authMailExecutor")
    Executor authMailExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(64);
        executor.setThreadNamePrefix("auth-mail-");
        executor.setRejectedExecutionHandler((task, pool) -> log.warn("인증 메일 큐가 가득 찼습니다."));
        return executor;
    }
}
