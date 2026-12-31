package com.project.rampway.security;

import com.project.rampway.common.exception.ApiException;
import org.springframework.security.core.Authentication;

// 관리자 필터의 회원 ID와 검증된 권한을 예약 조회 계약으로 변환한다.
public final class AdminSessionPrincipal {
    private AdminSessionPrincipal() {}

    public static SessionPrincipal from(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) throw ApiException.forbidden();
        try {
            long memberId = Long.parseLong(authentication.getName());
            String authority = authentication.getAuthorities().iterator().next().getAuthority();
            if (!authority.startsWith("ROLE_")) throw ApiException.forbidden();
            Role role = Role.valueOf(authority.substring(5));
            if (role != Role.FIELD_MANAGER && role != Role.SUPER_ADMIN) throw ApiException.forbidden();
            return new SessionPrincipal(memberId, null, role, null, null, null);
        } catch (IllegalArgumentException | java.util.NoSuchElementException invalid) {
            throw ApiException.forbidden();
        }
    }
}
