package com.project.rampway.auth.admin.service;

import com.project.rampway.auth.admin.dto.AdminLoginRequest;
import com.project.rampway.auth.admin.dto.AdminLoginResponse;
import com.project.rampway.members.entity.*;
import com.project.rampway.members.repository.*;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.security.*;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

// 활성 관리자만 로그인시키고 발급한 세션을 저장하거나 로그아웃 시 폐기한다.
@Service
@Transactional(readOnly = true)
public class AdminAuthenticationService {
    private final MemberRepository members;
    private final PasswordEncoder passwords;
    private final RampwayAccessTokens tokens;
    private final AdminScopeService scopes;
    private final String missingPassword;
    private final LoginSessionService sessions;

    public AdminAuthenticationService(
            MemberRepository members,
            PasswordEncoder passwords,
            RampwayAccessTokens tokens,
            AdminScopeService scopes,
            LoginSessionService sessions) {
        this.members = members;
        this.passwords = passwords;
        this.tokens = tokens;
        this.scopes = scopes;
        this.sessions = sessions;
        this.missingPassword = passwords.encode(UUID.randomUUID().toString());
    }

    // 활성 관리자만 비밀번호를 검증하여 JWT와 담당 범위를 반환한다.
    // USER는 비밀번호가 일치해도 거절하며 토큰 해시만 DB에 저장한다.
    @Transactional
    public Optional<AdminLoginResponse> login(AdminLoginRequest input) {
        // 계정이 없어도 준비된 비밀번호 해시를 비교해 아이디 존재 여부에 따른 응답 시간 차이를 줄인다.
        var found = members.findByLoginIdIgnoreCase(input.loginId());
        boolean matches =
                passwords.matches(
                        input.password(),
                        found.map(Member::getPasswordHash).orElse(missingPassword));
        if (!matches || found.isEmpty()) return Optional.empty();
        // 비밀번호 확인 뒤 계정을 잠그고 현재 역할·상태를 다시 검사해 정지·권한 변경과 로그인 발급의 경합을 막는다.
        var member = members.lockById(found.get().getId()).orElseThrow();
        if (!"ACTIVE".equals(member.getStatus()) || !com.project.rampway.security.AdminRole.fromMemberRole(member.getRole()).isAdministrator())
            return Optional.empty();
        member.recordLogin(
                java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        String token = tokens.issue(member.getId(), 0);
        sessions.register(member.getId(), token, tokens.validitySeconds());
        return Optional.of(
                new AdminLoginResponse(
                        token,
                        "Bearer",
                        tokens.validitySeconds(),
                        com.project.rampway.security.AdminRole.fromMemberRole(member.getRole()),
                        scopes.read(member.getId(), com.project.rampway.security.AdminRole.fromMemberRole(member.getRole()))));
    }

    // 세션 복원 시 활성 관리자의 로그인 아이디를 조회한다.
    public String loginId(long memberId) {
        return members.findById(memberId).filter(m -> "ACTIVE".equals(m.getStatus()))
                .orElseThrow(() -> new BadCredentialsException("회원 인증이 필요합니다.")).getLoginId();
    }

    // 계정을 잠근 뒤 해당 관리자의 미폐기 세션을 모두 폐기한다.
    // 회원 탈퇴·비밀번호 변경은 수행하지 않는다.
    @Transactional
    public void logout(long id) {
        var member =
                members.lockById(id)
                        .orElseThrow(() -> new BadCredentialsException("회원 인증이 필요합니다."));
        sessions.revoke(member.getId());
    }
}
