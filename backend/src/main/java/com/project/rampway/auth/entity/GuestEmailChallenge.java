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

// guest_email_challenges 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "guest_email_challenges")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class GuestEmailChallenge {
    // 가입 코드 검증 시각을 기록하고 예약 인증의 소비 상태와 분리한다.
    private Instant signupVerifiedAt;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Reservation reservationIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @Column(nullable = false)
    private UUID id;

    // purpose 컬럼에 매핑한다.
    @Column(nullable = false, length = 12)
    private String purpose;

    // 이메일 변경 코드를 발급받은 회원에게만 연결한다.
    private Long memberId;

    // email 컬럼에 매핑한다.
    @Column(nullable = false, length = 255)
    private String email;

    // reservation_id 컬럼에 매핑한다.
    @Column(name = "reservation_id")
    private Long reservationId;

    // booker_type 컬럼은 DB에서 계산한다.
    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT, org.hibernate.generator.EventType.UPDATE})
    @Column(insertable = false, updatable = false, length = 10)
    private String bookerType;

    // code_mac 컬럼에 매핑한다.
    @Column(nullable = false, length = 255)
    private String codeMac;

    // failed_attempts 컬럼에 매핑한다.
    private Integer failedAttempts;

    // 최초 발급은 0이고 같은 인증 흐름에서 재발송할 때마다 1씩 증가한다.
    @Column(nullable = false)
    private int resendCount;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    private Instant createdAt;

    // expires_at 컬럼에 매핑한다.
    @Column(nullable = false)
    private Instant expiresAt;

    // consumed_at 컬럼에 매핑한다.
    private Instant consumedAt;

    // revoked_at 컬럼에 매핑한다.
    private Instant revokedAt;
}
