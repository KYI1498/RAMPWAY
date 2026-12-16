package com.project.rampway.auth.service;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 기존 이메일은 유지하고 비밀번호와 새 주소의 인증을 통과한 뒤에만 바꾼다.
@Service
public class MemberEmailChanges {
    private final MemberRepository members;
    private final GuestSessions challenges;
    private final PasswordEncoder passwords;

    public MemberEmailChanges(MemberRepository members, GuestSessions challenges, PasswordEncoder passwords) {
        this.members = members;
        this.challenges = challenges;
        this.passwords = passwords;
    }

    // 현재 비밀번호를 확인해 로그인 토큰만으로는 새 주소를 등록할 수 없게 한다.
    @Transactional
    public AuthDtos.ChallengeResponse start(Long memberId, MemberDtos.EmailChange request) {
        Member member = lockEligibleMember(memberId);
        if (request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(request.currentPassword(), member.getPasswordHash())) {
            throw ApiException.unauthorized();
        }
        String email = request.email().strip().toLowerCase(Locale.ROOT);
        requireAvailableEmail(member, email);
        return challenges.startEmailChange(memberId, email);
    }

    // 인증 실패 횟수는 저장하고 성공한 경우에만 이메일과 인증 시각을 갱신한다.
    @Transactional(noRollbackFor = ApiException.class)
    public MemberDtos.VerifiedEmail confirm(Long memberId, AuthDtos.Verify request) {
        Member member = lockEligibleMember(memberId);
        String email = challenges.consumeEmailChange(memberId, request);
        // 발송 후 다른 회원이 주소를 등록했을 수 있어 중복을 다시 확인한다.
        requireAvailableEmail(member, email);
        Instant now = Instant.now();
        member.changeVerifiedEmail(email, now);
        return new MemberDtos.VerifiedEmail(email, now);
    }

    // 같은 회원의 발송과 인증을 직렬화하고 소셜 연결 상태를 매 요청마다 적용한다.
    private Member lockEligibleMember(Long memberId) {
        Member member = members.lockById(memberId).orElseThrow(ApiException::unauthorized);
        if (!"ACTIVE".equals(member.getStatus()) || member.getDeletedAt() != null) {
            throw ApiException.unauthorized();
        }
        if (!member.allowsEmailChange()) {
            throw new ApiException(ErrorCode.SOCIAL_EMAIL_CHANGE_FORBIDDEN);
        }
        return member;
    }

    // 현재 주소와 이미 사용 중인 주소에 대한 변경 요청을 중단한다.
    private void requireAvailableEmail(Member member, String email) {
        if (email.equalsIgnoreCase(member.getEmail())) {
            throw new ApiException(ErrorCode.EMAIL_UNCHANGED);
        }
        if (members.findByEmailIgnoreCase(email).isPresent()) {
            throw new ApiException(ErrorCode.EMAIL_ALREADY_IN_USE);
        }
    }
}
