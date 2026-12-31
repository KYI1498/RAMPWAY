package com.project.rampway.security;

import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.common.exception.LocalizedErrors;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.payments.repository.RefundRepository;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 고객 보안 체인을 통과하는 미리보기와 관리자·예약 저장 권한을 분리해 검사한다.
@SpringJUnitConfig(BookingPreviewSecurityTest.Config.class)
@WebAppConfiguration
class BookingPreviewSecurityTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    static class Config {
        @Bean JwtTokens tokens() { return mock(JwtTokens.class); }
        @Bean MemberSessions members() { return mock(MemberSessions.class); }
        @Bean GuestSessions guests() { return mock(GuestSessions.class); }
        @Bean AccessScopes scopes() {
            return new AccessScopes(mock(VesselAssignmentRepository.class), mock(StopAssignmentRepository.class),
                    mock(PaymentRepository.class), mock(RefundRepository.class));
        }
        @Bean SecurityErrors errors() { return new SecurityErrors(new ObjectMapper(), new LocalizedErrors(new StaticMessageSource())); }
        @Bean SecurityFilterChain chain(HttpSecurity http, JwtTokens tokens, MemberSessions members,
                GuestSessions guests, SecurityErrors errors, AccessScopes scopes) throws Exception {
            return new SecurityConfig().securityFilterChain(http, tokens, members, guests, errors, scopes,
                    new UrlBasedCorsConfigurationSource(), "");
        }
        @Bean Probe probe() { return new Probe(); }
    }

    @RestController
    static class Probe {
        @PostMapping({"/api/reservations/placement-preview", "/api/reservations/placement-preview/batch",
                "/api/reservations"})
        String accepted() { return "ok"; }
    }

    @Autowired WebApplicationContext context;
    @Autowired JwtTokens tokens;
    @Autowired MemberSessions members;
    @Autowired GuestSessions guests;
    MockMvc mvc;

    @BeforeEach void setup() {
        reset(tokens, members, guests);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }

    private void token(String value, Role role, String purpose) {
        Jwt jwt = mock(Jwt.class);
        when(tokens.decode(value)).thenReturn(jwt);
        when(jwt.getClaimAsString("kind")).thenReturn(role == Role.GUEST ? "guest" : "member");
        var actor = new SessionPrincipal(role == Role.GUEST ? null : 1L, 2L, role, purpose, null, null);
        if (role == Role.GUEST) when(guests.authenticate(jwt, value)).thenReturn(actor);
        else when(members.authenticate(jwt)).thenReturn(actor);
    }

    @Test void anonymousAndCustomerCanPreviewButCannotCreateAnonymously() throws Exception {
        token("user01", Role.USER, null);
        token("guest", Role.GUEST, "CREATE");
        for (String path : new String[]{"/api/reservations/placement-preview", "/api/reservations/placement-preview/batch"}) {
            mvc.perform(post(path)).andExpect(status().isOk());
            mvc.perform(post(path).header("Authorization", "Bearer user01")).andExpect(status().isOk());
            mvc.perform(post(path).header("Authorization", "Bearer guest")).andExpect(status().isOk());
        }
        mvc.perform(post("/api/reservations")).andExpect(status().isUnauthorized());
    }

    @Test void administrativeRolesCannotUseCustomerPreview() throws Exception {
        for (Role role : new Role[]{Role.ADMIN, Role.SUPER_ADMIN, Role.FIELD_MANAGER, Role.VESSEL_MANAGER}) {
            token(role.name(), role, null);
            mvc.perform(post("/api/reservations/placement-preview")
                    .header("Authorization", "Bearer " + role.name())).andExpect(status().isForbidden());
        }
    }
}
