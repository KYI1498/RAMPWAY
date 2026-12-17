package com.project.rampway.auth.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.auth.entity.RefreshSession;
import com.project.rampway.auth.repository.RefreshSessionRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

// 로그인 토큰은 해시로 저장하고 만료·폐기 상태를 확인해 세션 사용 여부를 판단한다.
@Service
@Transactional(readOnly = true)
public class LoginSessionService {
    private final RefreshSessionRepository sessions;

    public LoginSessionService(RefreshSessionRepository sessions) {
        this.sessions = sessions;
    }

    // 로그인 토큰의 SHA-256 해시와 만료 시각을 refresh_sessions에 저장한다.
    // 원문 토큰을 보관하지 않는다.
    @Transactional
    public void register(long member, String token, long validitySeconds) {
        Instant now = Instant.now().truncatedTo(MICROS);
        sessions.save(new RefreshSession(member, hash(token), now, now.plusSeconds(validitySeconds)));
    }

    // 회원 ID·토큰 해시·미폐기 여부·만료 시각을 함께 검사한다.
    public boolean active(long member, String token) {
        return sessions.existsByMemberIdAndTokenHashAndRevokedAtIsNullAndExpiresAtAfter(
                member, hash(token), Instant.now());
    }

    // 로그아웃 또는 역할·상태 변경 시 해당 계정의 활성 세션을 폐기한다.
    @Transactional
    public void revoke(long member) {
        sessions.revoke(member, Instant.now().truncatedTo(MICROS));
    }

    // 토큰 원문을 DB에 남기지 않고 동일한 세션인지 비교할 수 있도록 SHA-256 해시를 만든다.
    private String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }
}
