package com.project.rampway.security;

import com.project.rampway.common.exception.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import static org.junit.jupiter.api.Assertions.*;

class AdminSessionPrincipalTest {
    private UsernamePasswordAuthenticationToken authentication(String role) {
        return UsernamePasswordAuthenticationToken.authenticated(
                "8", null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
    }

    @Test
    void convertsAdminFilterPrincipal() {
        var actor = AdminSessionPrincipal.from(authentication("FIELD_MANAGER"));
        assertEquals(8L, actor.memberId());
        assertEquals(Role.FIELD_MANAGER, actor.role());
    }

    @Test
    void rejectsOtherRolesAndMissingAuthentication() {
        assertThrows(ApiException.class, () -> AdminSessionPrincipal.from(authentication("ADMIN")));
        assertThrows(ApiException.class, () -> AdminSessionPrincipal.from(null));
    }
}
