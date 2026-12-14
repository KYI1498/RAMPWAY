package com.project.rampway.member.service;

import com.project.rampway.access.service.AdminScopeService;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.dto.RampwayLoginRequest;
import com.project.rampway.member.dto.RampwayLoginResponse;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.security.RampwayAccessTokens;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/** 회원의 비밀번호와 활성 상태를 확인하고 JWT를 발급합니다. */
@Service
@Transactional(readOnly = true)
public class RampwayLoginService {

    private final RampwayMemberRepository members;
    private final PasswordEncoder passwords;
    private final RampwayAccessTokens tokens;
    private final AdminScopeService scopes;
    private final String unknownAccountHash;

    public RampwayLoginService(RampwayMemberRepository members, PasswordEncoder passwords, RampwayAccessTokens tokens,
                               AdminScopeService scopes) {
        this.members = members;
        this.passwords = passwords;
        this.tokens = tokens;
        this.scopes = scopes;
        this.unknownAccountHash = passwords.encode(UUID.randomUUID().toString());
    }

    public Optional<RampwayLoginResponse> login(RampwayLoginRequest request) {
        Optional<RampwayMember> member = members.findByLoginIdIgnoreCase(request.loginId());
        String hash = member.map(RampwayMember::getPasswordHash).orElse(unknownAccountHash);
        if (!passwords.matches(request.password(), hash)) {
            return Optional.empty();
        }

        return member.filter(account -> account.getStatus() == MemberStatus.ACTIVE)
                .map(account -> {
                    String accessToken = tokens.issue(account.getId(), account.getTokenVersion());
                    return new RampwayLoginResponse(accessToken, "Bearer", tokens.validitySeconds(), account.getRole(),
                            scopes.read(account.getId(), account.getRole()));
                });
    }
}
