package com.project.rampway.security;

import com.project.rampway.auth.admin.service.LoginSessionService;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import jakarta.servlet.Filter;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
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

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringJUnitConfig(BoardingBatchSecurityTest.Config.class)
@WebAppConfiguration
class BoardingBatchSecurityTest {
    @Configuration
    @EnableWebSecurity
    @EnableWebMvc
    static class Config {
        @Bean RampwayAccessTokens tokens() { return new RampwayAccessTokens("test-only-secret-".repeat(6), 3600); }
        @Bean MemberRepository members() { return mock(MemberRepository.class); }
        @Bean LoginSessionService sessions() { return mock(LoginSessionService.class); }
        @Bean Probe probe() { return new Probe(); }
        @Bean SecurityFilterChain chain(HttpSecurity http, RampwayAccessTokens tokens,
                MemberRepository members, LoginSessionService sessions) throws Exception {
            return new SecurityConfig().rampwayApiFilterChain(http, tokens, members, sessions,
                    new ObjectMapper(), new UrlBasedCorsConfigurationSource());
        }
    }
    @RestController
    static class Probe {
        @PostMapping({"/api/admin/passenger-batches/boarding", "/api/admin/vehicle-batches/LOAD",
                "/api/admin/vehicle-batches/UNLOAD", "/api/admin/vehicle-reservations",
                "/api/admin/vehicle-reservations/vehicle-lookup", "/api/admin/vehicle-reservations/1/payments",
                "/api/admin/vehicle-reservations/1/payments/confirm"})
        String accepted() { return "ok"; }
    }
    @Autowired WebApplicationContext context;
    @Autowired RampwayAccessTokens tokens;
    @Autowired MemberRepository members;
    @Autowired LoginSessionService sessions;
    MockMvc mvc;
    String bearer;

    @BeforeEach void setup() {
        reset(members, sessions);
        bearer = "Bearer " + tokens.issue(1L, 0);
        when(sessions.active(eq(1L), anyString())).thenReturn(true);
        mvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(context.getBean("springSecurityFilterChain", Filter.class)).build();
    }
    void role(Role role) {
        var member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(member.getStatus()).thenReturn("ACTIVE");
        when(member.getRole()).thenReturn(role);
        when(members.findById(1L)).thenReturn(Optional.of(member));
    }
    @Test void sharedBookingEndpointsAllowOnlyAdministratorRoles() throws Exception {
        for (Role current : new Role[]{Role.ADMIN,Role.SUPER_ADMIN,Role.FIELD_MANAGER,Role.VESSEL_MANAGER,Role.USER}) {
            role(current);
            for (String path : new String[]{"/api/admin/vehicle-reservations","/api/admin/vehicle-reservations/vehicle-lookup",
                    "/api/admin/vehicle-reservations/1/payments","/api/admin/vehicle-reservations/1/payments/confirm"}) {
                mvc.perform(post(path).header("Authorization",bearer))
                    .andExpect(current==Role.USER?status().isForbidden():status().isOk());
            }
        }
    }
    @Test void vesselCanBoardButOrdinaryAndSuperAdminCannot() throws Exception {
        role(Role.VESSEL_MANAGER);
        mvc.perform(post("/api/admin/passenger-batches/boarding").header("Authorization", bearer)).andExpect(status().isOk());
        role(Role.USER);
        mvc.perform(post("/api/admin/passenger-batches/boarding").header("Authorization", bearer)).andExpect(status().isForbidden());
        role(Role.SUPER_ADMIN);
        mvc.perform(post("/api/admin/passenger-batches/boarding").header("Authorization", bearer)).andExpect(status().isForbidden());
    }
    @Test void fieldCanBoardButCannotUnloadVehicles() throws Exception {
        role(Role.FIELD_MANAGER);
        mvc.perform(post("/api/admin/passenger-batches/boarding").header("Authorization", bearer)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/vehicle-batches/LOAD").header("Authorization", bearer)).andExpect(status().isOk());
        mvc.perform(post("/api/admin/vehicle-batches/UNLOAD").header("Authorization", bearer)).andExpect(status().isForbidden());
    }
    @Test void unauthenticatedAndRevokedSessionsAreRejected() throws Exception {
        role(Role.VESSEL_MANAGER);
        mvc.perform(post("/api/admin/passenger-batches/boarding")).andExpect(status().isUnauthorized());
        when(sessions.active(eq(1L), anyString())).thenReturn(false);
        mvc.perform(post("/api/admin/passenger-batches/boarding").header("Authorization", bearer)).andExpect(status().isUnauthorized());
    }
}
