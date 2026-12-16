package com.project.rampway.admin.auth.entity;

import jakarta.persistence.*;

import java.time.Instant;

// 로그인 토큰 해시와 생성·만료·폐기 시각을 refresh_sessions에 저장한다.
@Entity
@Table(name = "refresh_sessions")
public class LoginSession {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "member_id", nullable = false)
    private Long memberId;

    @Column(name = "token_hash", nullable = false, length = 255)
    private String tokenHash;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    protected LoginSession() {}

    public LoginSession(Long memberId, String tokenHash, Instant createdAt, Instant expiresAt) {
        this.memberId = memberId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }
}
