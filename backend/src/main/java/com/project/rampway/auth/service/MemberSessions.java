package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.entity.RefreshSession;
import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.entity.MemberConsent;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.repository.MemberConsentRepository;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 회원 인증과 세션 생성·회전·폐기를 처리한다.
@Service
@Transactional(readOnly = true)
public class MemberSessions {
    private final MemberRepository members;
    private final RefreshSessionRepository sessions;
    private final JwtTokens tokens;
    private final PasswordEncoder passwords;
    // 회원가입과 동의 이력은 같은 트랜잭션에서 기록한다.
    private final MemberConsentRepository consents;
    // 일반 가입의 이메일 증명을 회원과 같은 트랜잭션에서 소비한다.
    private final GuestSessions emailChallenges;
    // 로그인 조회 이후 잠금 대기 중에 바뀐 계정 상태를 다시 읽는다.
    private final EntityManager entityManager;
    // 없는 계정도 암호 검증 비용을 들여 응답 시간 차이를 줄인다.
    private final String dummyPasswordHash;
    // 프론트가 표시한 약관 버전을 서버의 현재 게시 버전과 대조한다.
    private final String termsVersion;
    private final String privacyVersion;

    public MemberSessions(MemberRepository members, RefreshSessionRepository sessions,
                          JwtTokens tokens, PasswordEncoder passwords, EntityManager entityManager,
                          MemberConsentRepository consents, GuestSessions emailChallenges,
                          @Value("${rampway.legal.terms-version}") String termsVersion,
                          @Value("${rampway.legal.privacy-version}") String privacyVersion) {
        this.members = members;
        this.sessions = sessions;
        this.tokens = tokens;
        this.passwords = passwords;
        this.entityManager = entityManager;
        this.consents = consents;
        this.emailChallenges = emailChallenges;
        this.termsVersion = termsVersion.strip();
        this.privacyVersion = privacyVersion.strip();
        this.dummyPasswordHash = passwords.encode(UUID.randomUUID().toString());
    }

    // 공개 가입은 USER만 만들며 필수 약관 두 종류를 같은 작업으로 기록한다.
    @Transactional
    public AuthDtos.MemberInfo signup(MemberDtos.Signup request) {
        if (request.emailVerificationToken() == null || request.emailVerificationToken().isBlank()) {
            throw new ApiException(ErrorCode.EMAIL_VERIFICATION_REQUIRED);
        }
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        emailChallenges.consumeSignup(email, request.emailVerificationToken());
        Member member = register(request, email, null);
        return new AuthDtos.MemberInfo(member.getId(), member.getLoginId(), member.getName(), member.getRole());
    }

    // 일반 및 Google 가입에서 비밀번호·약관 저장을 재사용한다.
    Member register(MemberDtos.Signup request, String verifiedEmail, String googleSubject) {
        validateConsentVersions(request.consents());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(ErrorCode.INVALID_SIGNUP);
        }
        // 신규 가입 값은 생성자로 한 번에 전달한다.
        Member member = new Member(request.loginId().strip(), passwords.encode(request.password()),
                request.name().strip(), verifiedEmail, request.phoneNumber().strip(),
                request.birthDate(), request.gender(), googleSubject, Instant.now());
        members.save(member);
        recordConsents(member, request.consents(), Instant.now());
        return member;
    }

    // 소셜 회원에게 일반 로그인용 비밀번호를 부여하지 않고 필수 약관만 기록한다.
    Member registerSocial(String name, String email, boolean verifiedEmail, java.util.List<MemberDtos.Consent> terms,
                          java.util.function.Consumer<Member> link, Instant now) {
        validateConsentVersions(terms);
        var member = new Member("social-" + UUID.randomUUID(), passwords.encode(UUID.randomUUID().toString()),
                name, email, null, null, null, null, verifiedEmail ? now : null);
        link.accept(member);
        members.save(member);
        recordConsents(member, terms, now);
        return member;
    }

    // 서버의 게시 버전과 필수 약관 두 종류를 확인한다.
    private void validateConsentVersions(List<MemberDtos.Consent> terms) {
        if (terms == null || terms.size() != 2
                || terms.stream().map(MemberDtos.Consent::documentType).distinct().count() != 2) {
            throw new ApiException(ErrorCode.INVALID_SIGNUP, "필수 약관을 확인해 주세요.");
        }
        if (termsVersion.isBlank() || privacyVersion.isBlank()) {
            throw new ApiException(ErrorCode.SIGNUP_POLICY_UNAVAILABLE);
        }
        for (MemberDtos.Consent consent : terms) {
            String expected = switch (consent.documentType()) {
                case TERMS -> termsVersion;
                case PRIVACY -> privacyVersion;
            };
            if (!expected.equals(consent.documentVersion().strip())) {
                throw new ApiException(ErrorCode.CONSENT_VERSION_MISMATCH);
            }
        }
    }

    // 회원과 약관 동의 이력을 같은 가입 트랜잭션에 저장한다.
    private void recordConsents(Member member, java.util.List<MemberDtos.Consent> terms, Instant now) {
        for (MemberDtos.Consent input : terms) {
            MemberConsent consent = new MemberConsent(
                    member.getId(), input.documentType().name(), input.documentVersion().strip(), now);
            // 할당형 복합 키는 신규 엔티티로 명시해 INSERT만 실행한다.
            entityManager.persist(consent);
        }
    }

    // 정상 회원의 로그인 시각을 기록하고 첫 토큰 쌍을 발급한다.
    @Transactional
    public AuthDtos.Tokens login(AuthDtos.Login request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw ApiException.unauthorized();
        }
        Member member = members.findByLoginIdIgnoreCase(request.loginId().strip()).orElse(null);
        String passwordHash = member == null ? dummyPasswordHash : member.getPasswordHash();
        if (!passwords.matches(request.password(), passwordHash) || member == null) {
            throw ApiException.unauthorized();
        }
        // 비밀번호 검증 뒤 계정 행을 잠그고 최신 상태를 재조회한다.
        member = members.lockById(member.getId()).orElseThrow(ApiException::unauthorized);
        entityManager.refresh(member, LockModeType.PESSIMISTIC_WRITE);
        if (!active(member) || !Objects.equals(passwordHash, member.getPasswordHash())) {
            throw ApiException.unauthorized();
        }
        Instant now = Instant.now();
        member.recordLogin(now);
        return issue(member, now);
    }

    // 잠금 획득 후 기존 세션을 한 번만 사용하여 새 세션으로 회전한다.
    @Transactional
    public AuthDtos.Tokens refresh(String rawToken) {
        LockedSession locked = resolveRefresh(rawToken);
        Instant now = Instant.now();
        if (!active(locked.member()) || !usable(locked.session(), now)) {
            throw ApiException.unauthorized();
        }
        locked.session().revoke(now);
        return issue(locked.member(), now);
    }

    // 로그아웃은 토큰 세션을 폐기해 연결된 액세스 토큰도 차단한다.
    @Transactional
    public void logout(String rawToken) {
        LockedSession locked = resolveRefresh(rawToken);
        locked.session().revoke(Instant.now());
    }

    // 서명된 액세스 토큰의 세션과 현재 회원 상태를 매 요청 확인한다.
    public SessionPrincipal authenticate(Jwt jwt) {
        if (!"access".equals(jwt.getClaimAsString("kind")) || !(jwt.getClaim("sid") instanceof Number id)) {
            throw ApiException.unauthorized();
        }
        RefreshSession session = sessions.findById(id.longValue()).orElseThrow(ApiException::unauthorized);
        if (!usable(session, Instant.now()) || !session.getMemberId().toString().equals(jwt.getSubject())) {
            throw ApiException.unauthorized();
        }
        Member member = members.findById(session.getMemberId()).filter(MemberSessions::active)
                .orElseThrow(ApiException::unauthorized);
        return new SessionPrincipal(member.getId(), session.getId(), member.getRole(), null, null, null);
    }

    // 새 리프레시 JWT의 MAC과 만료 정보를 기존 refresh_sessions에 저장한다.
    AuthDtos.Tokens issue(Member member, Instant now) {
        String subject = member.getId().toString();
        Instant expires = now.plus(JwtTokens.REFRESH_TTL);
        String refresh = tokens.issue("refresh", subject, null, now, expires);
        RefreshSession session = new RefreshSession(member.getId(), tokens.digest("refresh", refresh), now, expires);
        sessions.save(session);
        Instant accessExpires = now.plus(JwtTokens.ACCESS_TTL);
        String access = tokens.issue("access", subject, session.getId(), now, accessExpires);
        return new AuthDtos.Tokens(access, refresh, accessExpires,
                new AuthDtos.MemberInfo(member.getId(), member.getLoginId(), member.getName(), member.getRole()));
    }

    // 회원 행과 후보 세션의 잠금 순서를 유지해 동시 갱신을 직렬화한다.
    private LockedSession resolveRefresh(String rawToken) {
        Jwt jwt = tokens.decode(rawToken);
        if (!"refresh".equals(jwt.getClaimAsString("kind"))) {
            throw ApiException.unauthorized();
        }
        Long memberId;
        try {
            memberId = Long.valueOf(jwt.getSubject());
        } catch (NumberFormatException exception) {
            throw ApiException.unauthorized();
        }
        Member member = members.lockById(memberId).orElseThrow(ApiException::unauthorized);
        String digest = tokens.digest("refresh", rawToken);
        RefreshSession session = sessions.findByTokenHash(digest).orElseThrow(ApiException::unauthorized);
        if (!memberId.equals(session.getMemberId())) {
            throw ApiException.unauthorized();
        }
        return new LockedSession(member, session);
    }

    // 활성 회원의 현재 권한만 신뢰하며 비회원 역할은 별도로 처리한다.
    static boolean active(Member member) {
        return member != null && "ACTIVE".equals(member.getStatus()) && member.getDeletedAt() == null
                && member.getRole() != null && member.getRole() != Role.GUEST;
    }

    // 폐기 또는 만료된 세션은 인증에 사용할 수 없다.
    private static boolean usable(RefreshSession session, Instant now) {
        return session.getRevokedAt() == null && now.isBefore(session.getExpiresAt());
    }

    // 쓰기 트랜잭션에서 계정과 세션을 함께 전달한다.
    private record LockedSession(Member member, RefreshSession session) {}
}
