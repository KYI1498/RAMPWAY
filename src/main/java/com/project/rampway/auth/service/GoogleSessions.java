package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.GoogleAuthDtos;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 검증된 Google 계정의 가입·로그인·연결을 처리한다.
@Service
public class GoogleSessions {
    private final GoogleIdentity identities;
    private final MemberRepository members;
    private final MemberSessions sessions;
    private final PasswordEncoder passwords;
    private final jakarta.persistence.EntityManager entities;

    public GoogleSessions(GoogleIdentity identities, MemberRepository members,
                          MemberSessions sessions, PasswordEncoder passwords, jakarta.persistence.EntityManager entities) {
        this.identities = identities;
        this.members = members;
        this.sessions = sessions;
        this.passwords = passwords;
        this.entities = entities;
    }

    // 연결된 sub는 로그인하고 이메일만 일치하면 명시적 연결 단계로 안내한다.
    @Transactional
    public GoogleAuthDtos.Result login(String rawToken) {
        var google = identities.verify(rawToken);
        Member linked = members.findByGoogleSubject(google.subject()).orElse(null);
        if (linked != null) {
            Member member = members.lockById(linked.getId()).orElseThrow(ApiException::unauthorized);
            // 인증 요청에서 먼저 읽은 엔티티의 상태를 잠금 이후 DB 기준으로 갱신한다.
            verifyLinked(member, google);
            return signedIn(member);
        }
        var next = members.findByEmailIgnoreCase(google.email()).isPresent()
                ? GoogleAuthDtos.NextStep.LINK : GoogleAuthDtos.NextStep.SIGNUP;
        return new GoogleAuthDtos.Result(next, google.email(), google.name(), null);
    }

    // Google 가입에는 별도의 RampWay OTP를 발급하지 않는다.
    @Transactional
    public GoogleAuthDtos.Result signup(GoogleAuthDtos.Signup request) {
        var google = identities.verify(request.idToken());
        if (!google.email().equalsIgnoreCase(request.profile().email().strip())) {
            throw ApiException.forbidden();
        }
        if (!google.authoritativeEmail()) {
            throw new ApiException(ErrorCode.GOOGLE_EMAIL_NOT_AUTHORITATIVE);
        }
        if (members.findByEmailIgnoreCase(google.email()).isPresent()
                || members.findByGoogleSubject(google.subject()).isPresent()) {
            throw new ApiException(ErrorCode.GOOGLE_ACCOUNT_EXISTS);
        }
        // 동시 가입 시 이메일 및 Google 식별자의 DB 유일성 제약을 적용한다.
        Member member = sessions.register(request.profile(), google.email(), google.subject());
        return signedIn(member);
    }

    // 로그인된 일반 회원 본인과 현재 비밀번호를 검증한 뒤 연결한다.
    @Transactional
    public GoogleAuthDtos.Result link(SessionPrincipal principal, GoogleAuthDtos.Link request) {
        var google = identities.verify(request.idToken());
        Member member = members.lockById(principal.memberId()).orElseThrow(ApiException::unauthorized);
        if (!MemberSessions.active(member) || member.getRole() != Role.USER
                || !google.email().equalsIgnoreCase(member.getEmail())
                || request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(request.currentPassword(), member.getPasswordHash())) {
            throw ApiException.forbidden();
        }
        if (member.getGoogleSubject() != null && !member.getGoogleSubject().equals(google.subject())) {
            throw new ApiException(ErrorCode.GOOGLE_ACCOUNT_ALREADY_LINKED);
        }
        member.linkGoogleAccount(google.subject());
        return signedIn(member);
    }

    // 연동된 일반 사용자만 Google로 로그인할 수 있다.
    private void verifyLinked(Member member, GoogleIdentity.Identity google) {
        entities.refresh(member, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (!MemberSessions.active(member) || member.getRole() != Role.USER
                || !google.subject().equals(member.getGoogleSubject())) {
            throw ApiException.unauthorized();
        }
    }

    // 액세스·리프레시 발급은 일반 로그인과 같은 로직을 사용한다.
    private GoogleAuthDtos.Result signedIn(Member member) {
        Instant now = Instant.now();
        member.recordLogin(now);
        return new GoogleAuthDtos.Result(GoogleAuthDtos.NextStep.LOGIN, member.getEmail(), member.getName(),
                sessions.issue(member, now));
    }
}
