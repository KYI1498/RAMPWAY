package com.project.rampway.member.service;

import com.project.rampway.member.domain.MemberConsent;
import com.project.rampway.member.domain.MemberConsent.DocumentType;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.repository.RampwayMemberConsentRepository;
import com.project.rampway.member.dto.MemberResponse;
import com.project.rampway.member.dto.SignupRequest;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** 회원가입의 중복 검사와 약관 동의 이력 저장을 처리합니다. */
@Service
public class RampwayMemberService {

    private final RampwayMemberRepository memberRepository;
    private final PasswordEncoder passwordEncoder;
    private final RampwayMemberConsentRepository consents;

    public RampwayMemberService(RampwayMemberRepository memberRepository, PasswordEncoder passwordEncoder,
                                RampwayMemberConsentRepository consents) {
        this.memberRepository = memberRepository;
        this.passwordEncoder = passwordEncoder;
        this.consents = consents;
    }

    @Transactional
    public MemberResponse register(SignupRequest request) {
        if (!request.password().equals(request.passwordCheck())) {
            throw new SignupException("passwordCheck", "비밀번호가 일치하지 않습니다.");
        }
        if (memberRepository.existsByLoginIdIgnoreCase(request.loginId())) {
            throw new SignupException("loginId", "이미 사용 중인 아이디입니다.");
        }
        if (memberRepository.existsByEmailIgnoreCase(request.email())) {
            throw new SignupException("email", "이미 사용 중인 이메일입니다.");
        }

        RampwayMember member = new RampwayMember(request.loginId(), request.name(), passwordEncoder.encode(request.password()),
                request.email(), request.tel().strip());

        try {
            RampwayMember saved = memberRepository.saveAndFlush(member);
            Instant agreedAt = Instant.now();
            consents.saveAll(List.of(
                    new MemberConsent(saved, DocumentType.TERMS, request.termsVersion().strip(), agreedAt),
                    new MemberConsent(saved, DocumentType.PRIVACY, request.privacyVersion().strip(), agreedAt)
            ));
            return MemberResponse.from(saved);
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation) {
                String constraint = violation.getConstraintName();
                if ("members_login_id_key".equals(constraint) || "members_login_ci_uq".equals(constraint)) {
                    throw new SignupException("loginId", "이미 사용 중인 아이디입니다.");
                }
                if ("members_email_key".equals(constraint) || "members_email_ci_uq".equals(constraint)) {
                    throw new SignupException("email", "이미 사용 중인 이메일입니다.");
                }
            }
            throw ex;
        }
    }
}
