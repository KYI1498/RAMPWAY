package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.SocialRedirectDtos;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 제공자 계정과 기존 회원을 구분하고 신규 회원은 필수 약관에 동의했을 때만 생성한다.
@Service
@Transactional(readOnly = true)
public class SocialAccounts {
    private final MemberRepository members;
    private final MemberSessions sessions;
    private final EntityManager entities;

    public SocialAccounts(MemberRepository members, MemberSessions sessions, EntityManager entities) {
        this.members = members;
        this.sessions = sessions;
        this.entities = entities;
    }

    public SocialRedirectDtos.NextStep next(SocialProviderClient.Identity identity) {
        if (linked(identity).isPresent()) return SocialRedirectDtos.NextStep.LOGIN;
        if (identity.email() == null) {
            throw new ApiException(ErrorCode.SOCIAL_EMAIL_REQUIRED);
        }
        return members.findByEmailIgnoreCase(identity.email()).isPresent()
                ? SocialRedirectDtos.NextStep.LINK : SocialRedirectDtos.NextStep.SIGNUP;
    }

    @Transactional
    public SocialRedirectDtos.SessionResult finish(SocialProviderClient.Identity identity, List<MemberDtos.Consent> consents) {
        var linked = linked(identity);
        if (linked.isPresent()) {
            Member member = lock(linked.get().getId());
            if (!identity.subject().equals(subject(member, identity.provider()))) throw ApiException.unauthorized();
            return signIn(member);
        }
        var next = next(identity);
        if (next != SocialRedirectDtos.NextStep.SIGNUP || consents == null) {
            return new SocialRedirectDtos.SessionResult(next, null);
        }

        // 제공자에서 받은 이메일과 표시명으로 가입한다. 일반 가입 OTP는 소비하지 않는다.
        String name = identity.name() == null || identity.name().isBlank() ? "RampWay 회원" : identity.name().strip();
        int length = name.codePointCount(0, name.length());
        if (length > 50) name = name.substring(0, name.offsetByCodePoints(0, 50));
        return signIn(sessions.registerSocial(name, identity.email(), identity.emailVerified(), consents,
                member -> linkSubject(member, identity), Instant.now()));
    }

    // 같은 이메일이 있어도 현재 계정의 Bearer 인증을 확인한 뒤 명시적으로 연결한다.
    @Transactional
    public void link(SessionPrincipal principal, SocialProviderClient.Identity identity) {
        if (principal == null || principal.role() != Role.USER || principal.memberId() == null) {
            throw ApiException.forbidden();
        }
        Member member = lock(principal.memberId());
        if (identity.email() == null || !identity.email().equalsIgnoreCase(member.getEmail())
                || linked(identity).filter(other -> !other.getId().equals(member.getId())).isPresent()) {
            throw ApiException.forbidden();
        }
        String current = subject(member, identity.provider());
        if (current != null && !current.equals(identity.subject())) {
            throw new ApiException(ErrorCode.SOCIAL_ACCOUNT_ALREADY_LINKED);
        }
        linkSubject(member, identity);
    }

    private Member lock(Long id) {
        Member member = members.lockById(id).orElseThrow(ApiException::unauthorized);
        entities.refresh(member, LockModeType.PESSIMISTIC_WRITE);
        if (!MemberSessions.active(member) || member.getRole() != Role.USER) throw ApiException.unauthorized();
        return member;
    }

    private SocialRedirectDtos.SessionResult signIn(Member member) {
        Instant now = Instant.now();
        member.recordLogin(now);
        return new SocialRedirectDtos.SessionResult(SocialRedirectDtos.NextStep.LOGIN, sessions.issue(member, now));
    }

    private Optional<Member> linked(SocialProviderClient.Identity identity) {
        return switch (identity.provider()) {
            case GOOGLE -> members.findByGoogleSubject(identity.subject());
            case NAVER -> members.findByNaverSubject(identity.subject());
            case KAKAO -> members.findByKakaoSubject(identity.subject());
        };
    }

    private String subject(Member member, SocialRedirectDtos.Provider provider) {
        return switch (provider) {
            case GOOGLE -> member.getGoogleSubject();
            case NAVER -> member.getNaverSubject();
            case KAKAO -> member.getKakaoSubject();
        };
    }

    private void linkSubject(Member member, SocialProviderClient.Identity identity) {
        switch (identity.provider()) {
            case GOOGLE -> member.linkGoogleAccount(identity.subject());
            case NAVER -> member.linkNaverAccount(identity.subject());
            case KAKAO -> member.linkKakaoAccount(identity.subject());
        }
    }
}
