package com.project.rampway.member.service;

import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/** 계정 복구 메일 발송 조건과 일회용 비밀번호 재설정 토큰을 관리합니다. */
@Service
public class AccountRecoveryService {

    private static final Duration MAIL_INTERVAL = Duration.ofMinutes(1);
    private static final Duration TOKEN_LIFETIME = Duration.ofMinutes(20);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final RampwayMemberRepository members;
    private final PasswordEncoder passwordEncoder;

    public AccountRecoveryService(RampwayMemberRepository members, PasswordEncoder passwordEncoder) {
        this.members = members;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public Optional<Delivery> prepareLoginIdMail(String email) {
        Instant now = Instant.now();
        return findActiveAccount(email)
                .filter(member -> member.reserveLoginIdMail(now, now.minus(MAIL_INTERVAL)))
                .map(member -> new Delivery(member.getEmail(), member.getLoginId()));
    }

    @Transactional
    public Optional<Delivery> preparePasswordMail(String email) {
        Instant now = Instant.now();
        return findActiveAccount(email)
                .filter(member -> member.reservePasswordMail(now, now.minus(MAIL_INTERVAL)))
                .map(member -> {
                    byte[] secret = new byte[32];
                    RANDOM.nextBytes(secret);
                    String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
                    member.issuePasswordReset(hash(token), now.plus(TOKEN_LIFETIME));
                    return new Delivery(member.getEmail(), token);
                });
    }

    @Transactional
    public boolean resetPassword(String token, String newPassword) {
        return members.findByPasswordResetTokenHash(hash(token))
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .filter(member -> member.hasValidPasswordReset(Instant.now()))
                .map(member -> {
                    member.usePasswordReset(passwordEncoder.encode(newPassword));
                    return true;
                })
                .orElse(false);
    }

    private Optional<RampwayMember> findActiveAccount(String email) {
        var matches = members.findAllByEmailIgnoreCase(email);
        if (matches.size() != 1 || matches.getFirst().getStatus() != MemberStatus.ACTIVE) {
            return Optional.empty();
        }
        return Optional.of(matches.getFirst());
    }

    private static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record Delivery(String email, String value) {
    }
}
