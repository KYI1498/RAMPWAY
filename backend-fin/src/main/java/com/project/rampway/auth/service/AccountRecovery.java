package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.RecoveryDtos;
import com.project.rampway.auth.repository.RefreshSessionRepository;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.SessionPrincipal;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 등록 이메일 기반 복구와 인증 회원의 비밀번호 변경을 처리한다.
@Service
public class AccountRecovery {
    // 새 토큰은 이전 토큰을 대체하고 같은 유형 메일은 계정당 1분 간격으로 보낸다.
    private static final Duration RESET_TTL = Duration.ofMinutes(20);
    private static final Duration MAIL_COOLDOWN = Duration.ofMinutes(1);
    private static final String RESET_KIND = "password-reset";

    private final MemberRepository members;
    private final RefreshSessionRepository sessions;
    private final JwtTokens tokens;
    private final PasswordEncoder passwords;
    private final ApplicationEventPublisher events;
    private final EntityManager entities;
    private final String resetUrl;

    public AccountRecovery(MemberRepository members, RefreshSessionRepository sessions, JwtTokens tokens,
                           PasswordEncoder passwords, ApplicationEventPublisher events, EntityManager entities,
                           @Value("${rampway.security.password-reset-url}") String resetUrl) {
        this.members = members;
        this.sessions = sessions;
        this.tokens = tokens;
        this.passwords = passwords;
        this.events = events;
        this.entities = entities;
        // 요청 헤더에서 링크 호스트를 추론하지 않고 배포 설정의 주소만 사용한다.
        URI url = URI.create(resetUrl);
        boolean localHttp = "http".equalsIgnoreCase(url.getScheme())
                && ("localhost".equalsIgnoreCase(url.getHost()) || "127.0.0.1".equals(url.getHost()));
        if ((!localHttp && !"https".equalsIgnoreCase(url.getScheme())) || url.getHost() == null
                || url.getUserInfo() != null || url.getRawFragment() != null) {
            throw new IllegalArgumentException("비밀번호 재설정 URL은 프래그먼트 없는 HTTPS 주소여야 합니다.");
        }
        this.resetUrl = url.toASCIIString();
    }

    // 일치하는 활성 계정에만 안내 메일을 예약하고 HTTP 결과는 동일하게 유지한다.
    @Transactional
    public void findLogin(RecoveryDtos.FindLogin request) {
        Member member = lockByEmail(request.email());
        Instant now = Instant.now();
        if (!active(member) || member.getEmailVerifiedAt() == null || !member.getName().equals(request.name().strip())
                || throttled(member.getLoginIdMailRequestedAt(), now)) {
            return;
        }
        member.recordLoginIdMailRequest(now);
        events.publishEvent(new AuthMail(member.getEmail(), "RampWay 아이디 안내",
                "가입한 아이디는 " + member.getLoginId() + "입니다."));
    }

    // 잠금 상태에서 새 재설정 토큰의 MAC만 저장하고 등록 주소로 링크를 발송한다.
    @Transactional
    public void requestReset(RecoveryDtos.RequestReset request) {
        Member member = lockByEmail(request.email());
        Instant now = Instant.now();
        if (!active(member) || member.getEmailVerifiedAt() == null || !member.getLoginId().equalsIgnoreCase(request.loginId().strip())
                || throttled(member.getPasswordResetRequestedAt(), now)) {
            return;
        }
        String raw = tokens.issue(RESET_KIND, member.getId().toString(), null, now, now.plus(RESET_TTL));
        member.issuePasswordReset(now, tokens.digest(RESET_KIND, raw));
        // 프래그먼트는 HTTP 요청 및 Referer에 전달되지 않는다.
        events.publishEvent(new AuthMail(member.getEmail(), "RampWay 비밀번호 재설정",
                "20분 이내에 다음 링크에서 비밀번호를 변경해 주세요.\n" + resetUrl + "#token=" + raw));
    }

    // 일회 토큰 소비, 비밀번호 업데이트, 세션 폐기를 한 트랜잭션에 묶는다.
    @Transactional
    public void reset(RecoveryDtos.Reset request) {
        Long memberId = resetSubject(request.token());
        Member member = members.lockById(memberId).orElse(null);
        String digest = tokens.digest(RESET_KIND, request.token());
        if (!active(member) || member.getEmailVerifiedAt() == null || member.getPasswordResetTokenHash() == null
                || !MessageDigest.isEqual(digest.getBytes(StandardCharsets.US_ASCII),
                    member.getPasswordResetTokenHash().getBytes(StandardCharsets.US_ASCII))) {
            throw invalidToken();
        }
        // 행 잠금 대기 중 토큰 만료 시각이 지났는지 다시 확인한다.
        resetSubject(request.token());
        replacePassword(member, request.newPassword());
        sessions.revokeAllForMember(member.getId(), Instant.now());
    }

    // 로그인된 본인의 현재 비밀번호를 확인한 뒤 비밀번호를 변경한다.
    @Transactional
    public void changePassword(SessionPrincipal principal, MemberDtos.PasswordPatch request) {
        Member member = members.lockById(principal.memberId()).orElse(null);
        if (!active(member) || request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(request.currentPassword(), member.getPasswordHash())) {
            throw ApiException.unauthorized();
        }
        // 잠금을 기다리는 동안 현재 세션이 폐기되었으면 변경을 중단한다.
        Instant now = Instant.now();
        sessions.findById(principal.sessionId())
                .filter(session -> session.getMemberId().equals(member.getId())
                        && session.getRevokedAt() == null && now.isBefore(session.getExpiresAt()))
                .orElseThrow(ApiException::unauthorized);
        replacePassword(member, request.newPassword());
        sessions.revokeOtherSessions(member.getId(), principal.sessionId(), now);
    }

    // 모든 세션 생성·갱신 과정과 동일한 회원 행 잠금 아래 호출한다.
    private void replacePassword(Member member, String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(ErrorCode.INVALID_PASSWORD);
        }
        member.changePassword(passwords.encode(password));
    }

    // 조회와 잠금 사이에 주소가 바뀌어도 예전 주소를 신뢰하지 않는다.
    private Member lockByEmail(String email) {
        String normalized = email.strip().toLowerCase(Locale.ROOT);
        Member member = members.findByEmailIgnoreCase(normalized).orElse(null);
        if (member == null) {
            return null;
        }
        entities.refresh(member, LockModeType.PESSIMISTIC_WRITE);
        return member.getEmail().equalsIgnoreCase(normalized) ? member : null;
    }

    // 다른 종류의 JWT, 만료 토큰, 잘못된 주체를 공통 입력 오류로 처리한다.
    private Long resetSubject(String raw) {
        try {
            var jwt = tokens.decode(raw);
            if (RESET_KIND.equals(jwt.getClaimAsString("kind"))) {
                return Long.valueOf(jwt.getSubject());
            }
        } catch (ApiException | NumberFormatException exception) {
            throw invalidToken();
        }
        throw invalidToken();
    }

    // 정지·탈퇴한 계정에는 복구 메일을 보내지 않는다.
    private static boolean active(Member member) {
        return member != null && "ACTIVE".equals(member.getStatus()) && member.getDeletedAt() == null;
    }

    // 발송 제한 상태를 응답으로 노출하지 않는다.
    private static boolean throttled(Instant last, Instant now) {
        return last != null && now.isBefore(last.plus(MAIL_COOLDOWN));
    }

    // 만료, 대체, 재사용에 동일한 응답을 반환한다.
    private static ApiException invalidToken() {
        return new ApiException(ErrorCode.INVALID_RESET_TOKEN);
    }
}
