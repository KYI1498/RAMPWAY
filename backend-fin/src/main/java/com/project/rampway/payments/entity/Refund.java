package com.project.rampway.payments.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// refunds 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "refunds")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Refund {
    // JPA에서 기존 환불을 읽을 때 사용한다.
    protected Refund() {}

    // 결제사에 실제 환불하기 전이므로 요청 상태와 계산 근거만 저장한다.
    public Refund(Long paymentId, Long requestedBy, String idempotencyKey, long cancellationAmount,
                  long cancellationFee, String reason, Instant requestedAt) {
        this.paymentId = paymentId;
        this.requestedBy = requestedBy;
        this.idempotencyKey = idempotencyKey;
        this.cancellationAmount = cancellationAmount;
        this.cancellationFee = cancellationFee;
        this.refundAmount = cancellationAmount - cancellationFee;
        this.refundDetails = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode()
                .put("source", "RESERVATION_CANCELLATION");
        this.reason = reason;
        this.status = "REQUESTED";
        this.requestedAt = requestedAt;
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // payment_id 컬럼에 매핑한다.
    @Column(name = "payment_id", nullable = false)
    private Long paymentId;

    // payment_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id", insertable = false, updatable = false)
    private Payment paymentIdReference;

    // requested_by 컬럼에 매핑한다.
    @Column(name = "requested_by")
    private Long requestedBy;

    // requested_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by", insertable = false, updatable = false)
    private Member requestedByReference;

    // refund_key 컬럼에 매핑한다.
    @Column(name = "refund_key", unique = true, length = 255)
    private String refundKey;

    // idempotency_key 컬럼에 매핑한다.
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    // cancellation_amount 컬럼에 매핑한다.
    @Column(name = "cancellation_amount", nullable = false)
    private Long cancellationAmount;

    // cancellation_fee 컬럼에 매핑한다.
    @Column(name = "cancellation_fee")
    private Long cancellationFee;

    // refund_amount 컬럼에 매핑한다.
    @Column(name = "refund_amount", nullable = false)
    private Long refundAmount;

    // refund_details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "refund_details", nullable = false, columnDefinition = "jsonb")
    private JsonNode refundDetails;

    // reason 컬럼에 매핑한다.
    @Column(name = "reason", columnDefinition = "text")
    private String reason;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // requested_at 컬럼에 매핑한다.
    @Column(name = "requested_at")
    private Instant requestedAt;

    // refunded_at 컬럼에 매핑한다.
    @Column(name = "refunded_at")
    private Instant refundedAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;
}
