package com.project.rampway.security;

import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import jakarta.servlet.DispatcherType;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Executor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

// v4.1 경로별 역할을 적용하고 나머지 경로는 기본 차단한다.
@Slf4j
@Configuration
@EnableAsync
@EnableMethodSecurity
public class SecurityConfig {
    // 일반 API는 Bearer로 인증하고 소셜 로그인에서만 별도 임시 세션을 사용한다.
    @Bean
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
                                "/api/auth/refresh",
                                "/api/auth/logout",
                                "/api/auth/guest/challenges",
                                "/api/auth/guest/challenges/verify",
                                "/api/auth/guest/challenges/resend",
                                "/api/reservations/availability")
                                .permitAll()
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
                                "/api/voyage-stops/{id}/placement-plans",
                                "/api/placement-plans/{id}",
                                "/api/placement-jobs/{id}",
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
                        .requestMatchers(HttpMethod.POST,
                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/board",
                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/no-show")
                                .hasRole("FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/admin/boarding-stops")
                                .hasAnyRole("VESSEL_MANAGER", "FIELD_MANAGER")
                        .requestMatchers(HttpMethod.GET, "/api/admin/voyage-stops/{stop}/boarding-calls", "/api/admin/boarding-notifications")
                                .hasAnyRole("VESSEL_MANAGER", "FIELD_MANAGER")
                        .requestMatchers(HttpMethod.POST,
                                "/api/admin/voyage-stops/{stop}/boarding-calls",
                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/recall",
                                "/api/admin/voyage-stops/{stop}/boarding-calls/{id}/skip")
                                .hasRole("VESSEL_MANAGER")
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
