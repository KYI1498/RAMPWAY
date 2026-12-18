package com.project.rampway.auth.entity;

import com.project.rampway.reservations.entity.Reservation;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// guest_booking_sessions 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "guest_booking_sessions")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class GuestBookingSession {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "email_challenge_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private GuestEmailChallenge emailChallengeIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Reservation reservationIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // email_challenge_id 컬럼에 매핑한다.
    @Column(name = "email_challenge_id", nullable = false)
    private UUID emailChallengeId;

    // purpose 컬럼에 매핑한다.
    @Column(name = "purpose", nullable = false, length = 10)
    private String purpose;

    // email 컬럼에 매핑한다.
    @Column(name = "email", nullable = false, length = 255)
    private String email;

    // reservation_id 컬럼에 매핑한다.
    @Column(name = "reservation_id")
    private Long reservationId;

    // booker_type 컬럼은 DB에서 계산한다.
    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT, org.hibernate.generator.EventType.UPDATE})
    @Column(name = "booker_type", insertable = false, updatable = false, length = 10)
    private String bookerType;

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

    // consumed_at 컬럼에 매핑한다.
    @Column(name = "consumed_at")
    private Instant consumedAt;

    // revoked_at 컬럼에 매핑한다.
    @Column(name = "revoked_at")
    private Instant revokedAt;
}
