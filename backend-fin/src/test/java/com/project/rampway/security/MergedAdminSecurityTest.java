package com.project.rampway.security;

import com.project.rampway.auth.admin.service.LoginSessionService;
import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import jakarta.servlet.Filter;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import tools.jackson.databind.ObjectMapper;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitWebConfig(MergedAdminSecurityTest.Config.class)
@TestPropertySource(properties = "rampway.security.cors-origins=http://localhost:5174")
class MergedAdminSecurityTest {
    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class Config {
        @Bean RampwayAccessTokens tokens() { return mock(RampwayAccessTokens.class); }
        @Bean MemberRepository repository() { return mock(MemberRepository.class); }
        @Bean LoginSessionService sessions() { return mock(LoginSessionService.class); }
        @Bean JwtTokens jwt() { return mock(JwtTokens.class); }
        @Bean MemberSessions members() { return mock(MemberSessions.class); }
        @Bean GuestSessions guests() { return mock(GuestSessions.class); }
        @Bean SecurityErrors errors() { return mock(SecurityErrors.class); }
        @Bean AccessScopes scopes() { return mock(AccessScopes.class); }
        @Bean ObjectMapper json() { return new ObjectMapper(); }
        @Bean Routes routes() { return new Routes(); }
    }

    @RestController
    static class Routes {
        @GetMapping("/api/voyage-stops/{id}/whitelist-space") String whitelist() { return "ok"; }
        @PostMapping("/api/voyage-stops/{id}/placement-jobs") String placement() { return "ok"; }
        @PostMapping("/api/admin/voyage-stops/{stop}/boarding-calls/{id}/board") String board() { return "ok"; }
    }

    @Autowired WebApplicationContext context;
    @Autowired @Qualifier("springSecurityFilterChain") Filter filter;
    @Autowired RampwayAccessTokens tokens;
    @Autowired MemberRepository repository;
    @Autowired LoginSessionService sessions;
    MockMvc mvc;

    @BeforeEach void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filter).build();
        for (var role : new Role[] {Role.VESSEL_MANAGER, Role.FIELD_MANAGER}) {
            long id = role == Role.VESSEL_MANAGER ? 1L : 2L;
            String token = role.name();
            var member = mock(Member.class);
            when(member.getId()).thenReturn(id);
            when(member.getStatus()).thenReturn("ACTIVE");
            when(member.getRole()).thenReturn(role);
            when(tokens.identity(token)).thenReturn(Optional.of(new RampwayAccessTokens.AccessIdentity(id, 0)));
            when(repository.findById(id)).thenReturn(Optional.of(member));
            when(sessions.active(id, token)).thenReturn(true);
        }
    }

    @Test void placementAndWhitelistRequireVesselManager() throws Exception {
        String path = "/api/voyage-stops/1/whitelist-space";
        mvc.perform(get(path)).andExpect(status().isUnauthorized());
        mvc.perform(get(path).header("Authorization", "Bearer FIELD_MANAGER")).andExpect(status().isForbidden());
        mvc.perform(get(path).header("Authorization", "Bearer VESSEL_MANAGER")).andExpect(status().isOk());
        mvc.perform(post("/api/voyage-stops/1/placement-jobs")
                .header("Authorization", "Bearer VESSEL_MANAGER")).andExpect(status().isOk());
    }

    @Test void boardingConfirmationRequiresFieldManager() throws Exception {
        String path = "/api/admin/voyage-stops/1/boarding-calls/1/board";
        mvc.perform(post(path).header("Authorization", "Bearer VESSEL_MANAGER")).andExpect(status().isForbidden());
        mvc.perform(post(path).header("Authorization", "Bearer FIELD_MANAGER")).andExpect(status().isOk());
    }
}