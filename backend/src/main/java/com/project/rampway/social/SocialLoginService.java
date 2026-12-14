package com.project.rampway.social;

import com.project.rampway.access.service.AdminScopeService;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.dto.RampwayLoginResponse;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.security.RampwayAccessTokens;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** 소셜 계정 연결을 검증하고 연결된 회원에게 액세스 토큰을 발급합니다. */
@Service
class SocialLoginService {

    private final SocialAccountRepository accounts;
    private final RampwayMemberRepository members;
    private final RampwayAccessTokens tokens;
    private final PasswordEncoder passwords;
    private final AdminScopeService scopes;

    SocialLoginService(SocialAccountRepository accounts, RampwayMemberRepository members, RampwayAccessTokens tokens,
                       PasswordEncoder passwords, AdminScopeService scopes) {
        this.accounts = accounts;
        this.members = members;
        this.tokens = tokens;
        this.passwords = passwords;
        this.scopes = scopes;
    }

    @Transactional(readOnly = true)
    public boolean confirmsPassword(Long memberId, String password) {
        return members.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(member -> passwords.matches(password, member.getPasswordHash()))
                .orElse(false);
    }

    @Transactional
    public Optional<Long> link(Long memberId, SocialProvider provider, String subject) {
        Optional<RampwayMember> owner = members.findByIdForUpdate(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE);
        if (owner.isEmpty()) {
            return Optional.empty();
        }
        var existing = accounts.findByProviderAndProviderSubject(provider, subject);
        if (existing.isPresent()) {
            return existing.filter(account -> memberId.equals(account.member().getId())).map(account -> memberId);
        }
        if (accounts.existsByMemberIdAndProvider(memberId, provider)) {
            return Optional.empty();
        }
        accounts.saveAndFlush(new SocialAccount(provider, subject, owner.get()));
        return Optional.of(memberId);
    }

    @Transactional(readOnly = true)
    public Optional<Long> findMember(SocialProvider provider, String subject) {
        return accounts.findByProviderAndProviderSubject(provider, subject)
                .map(SocialAccount::member)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(RampwayMember::getId);
    }

    @Transactional(readOnly = true)
    public Optional<RampwayLoginResponse> issue(Long memberId) {
        return members.findById(memberId)
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(member -> {
                    String accessToken = tokens.issue(member.getId(), member.getTokenVersion());
                    return new RampwayLoginResponse(accessToken, "Bearer", tokens.validitySeconds(), member.getRole(),
                            scopes.read(member.getId(), member.getRole()));
                });
    }
}
