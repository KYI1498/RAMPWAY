package com.project.rampway.auth.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// refresh_sessions 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "refresh_sessions")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class RefreshSession {
    // JPA가 저장된 로그인 세션을 읽을 때 사용하는 기본 생성자다.
    protected RefreshSession() {}

    // 로그인 세션은 토큰 원문 대신 해시와 유효 기간을 저장한다.
    public RefreshSession(Long memberId, String tokenHash, Instant createdAt, Instant expiresAt) {
        this.memberId = memberId;
        this.tokenHash = tokenHash;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    // 로그인 세션을 폐기하고 최초 폐기 시각을 유지한다.
    public void revoke(Instant now) {
        if (revokedAt == null) {
            revokedAt = now;
        }
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // member_id 컬럼에 매핑한다.
    @Column(name = "member_id", nullable = false)
    private Long memberId;

    // member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", insertable = false, updatable = false)
    private Member memberIdReference;

    // token_hash 컬럼에 매핑한다.
    @Column(name = "token_hash", nullable = false, unique = true, length = 255)
    private String tokenHash;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // expires_at 컬럼에 매핑한다.
    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    // revoked_at 컬럼에 매핑한다.
    @Column(name = "revoked_at")
    private Instant revokedAt;
}
