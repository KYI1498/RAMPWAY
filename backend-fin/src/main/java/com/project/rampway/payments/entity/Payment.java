package com.project.rampway.payments.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.reservations.entity.Reservation;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// payments 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "payments")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class Payment {
    // JPA가 결제 행을 읽는 데 사용하는 생성자다.
    public Payment() {}

    // 차액 결제는 예약 원본의 최초 주문과 별도의 결제 행으로 저장한다.
    public Payment(Long reservationId, String orderNumber, long amount, String idempotencyKey, Instant requestedAt) {
        this.reservationId = reservationId;
        this.orderNumber = orderNumber;
        this.amount = amount;
        this.idempotencyKey = idempotencyKey;
        this.requestedAt = requestedAt;
        this.provider = "TOSS_PAYMENTS";
        this.purpose = "ADDITIONAL";
        this.status = "PENDING";
    }

    // 토스 호출 전에 결제 키를 저장해 재시도에서도 같은 승인 요청을 사용한다.
    public void beginApproval(String key) {
        paymentKey = key;
    }

    // 결제사가 입금 또는 승인을 완료한 시각을 저장한다.
    public void completeApproval(Instant approvedAt, String method) {
        status = "PAID";
        paidAt = approvedAt;
        paymentMethod = method;
    }

    // 실패가 확정되면 결제 시도를 종료하고 예약의 승인 대기 점유를 해제한다.
    public void rejectApproval(String failureCode) {
        status = "FAILED";
        failureReason = failureCode;
    }

    // 예약 취소 후 미승인 결제 시도는 더 이상 사용할 수 없다.
    public void cancelPending() {
        if ("PENDING".equals(status)) {
            status = "CANCELLED";
        }
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // reservation_id 컬럼에 매핑한다.
    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    // reservation_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", insertable = false, updatable = false)
    private Reservation reservationIdReference;

    // order_number 컬럼에 매핑한다.
    @Column(name = "order_number", nullable = false, unique = true, length = 100)
    private String orderNumber;

    // payment_key 컬럼에 매핑한다.
    @Column(name = "payment_key", unique = true, length = 255)
    private String paymentKey;

    // provider 컬럼에 매핑한다.
    @Column(name = "provider", length = 30)
    private String provider;

    // payment_method 컬럼에 매핑한다.
    @Column(name = "payment_method", length = 30)
    private String paymentMethod;

    // amount 컬럼에 매핑한다.
    @Column(name = "amount", nullable = false)
    private Long amount;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 30)
    private String status;

    // failure_reason 컬럼에 매핑한다.
    @Column(name = "failure_reason", columnDefinition = "text")
    private String failureReason;

    // requested_at 컬럼에 매핑한다.
    @Column(name = "requested_at")
    private Instant requestedAt;

    // paid_at 컬럼에 매핑한다.
    @Column(name = "paid_at")
    private Instant paidAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // purpose 컬럼에 매핑한다.
    @Column(name = "purpose", length = 20)
    private String purpose;

    // idempotency_key 컬럼에 매핑한다.
    @Column(name = "idempotency_key", unique = true, length = 100)
    private String idempotencyKey;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Payment createForAdmin() {
        var entity = new Payment();
        entity.status = "PENDING";
        entity.purpose = "INITIAL";
        return entity;
    }
}
