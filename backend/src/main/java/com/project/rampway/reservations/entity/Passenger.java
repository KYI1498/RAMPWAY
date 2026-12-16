package com.project.rampway.reservations.entity;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.fares.entity.Fare;
import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// passengers 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "passengers")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Passenger {
    // 이미 부분 취소된 승객은 기존 상태를 유지한다.
    public void cancelReservation() {
        if ("RESERVED".equals(status)) {
            status = "CANCELLED";
        }
    }

    // JPA가 저장된 여객을 읽을 때 사용한다.
    protected Passenger() {}

    // 예약에 필요한 여객 정보와 서버가 계산한 운임·추정 중량을 기록한다.
    public Passenger(Long reservationId, Long fareId, String name, LocalDate birthDate,
                     String passengerType, BigDecimal estimatedWeightKg, long fareAmount) {
        this.reservationId = reservationId;
        this.fareId = fareId;
        this.name = name;
        this.birthDate = birthDate;
        this.passengerType = passengerType;
        this.estimatedWeightKg = estimatedWeightKg;
        this.fareAmount = fareAmount;
        this.status = "RESERVED";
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

    // fare_id 컬럼에 매핑한다.
    @Column(name = "fare_id", nullable = false)
    private Long fareId;

    // fare_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "fare_id", insertable = false, updatable = false)
    private Fare fareIdReference;

    // name 컬럼에 매핑한다.
    @Column(name = "name", nullable = false, length = 50)
    private String name;

    // birth_date 컬럼에 매핑한다.
    @Column(name = "birth_date", nullable = false)
    private LocalDate birthDate;

    // gender 컬럼에 매핑한다.
    @Column(name = "gender", length = 20)
    private String gender;

    // phone_number 컬럼에 매핑한다.
    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    // nationality 컬럼에 매핑한다.
    @Column(name = "nationality", length = 50)
    private String nationality;

    // passenger_type 컬럼에 매핑한다.
    @Column(name = "passenger_type", nullable = false, length = 20)
    private String passengerType;

    // estimated_weight_kg 컬럼에 매핑한다.
    @Column(name = "estimated_weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal estimatedWeightKg;

    // fare_amount 컬럼에 매핑한다.
    @Column(name = "fare_amount", nullable = false)
    private Long fareAmount;

    // ticket_number 컬럼에 매핑한다.
    @Column(name = "ticket_number", unique = true, length = 50)
    private String ticketNumber;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // boarded_at 컬럼에 매핑한다.
    @Column(name = "boarded_at")
    private Instant boardedAt;

    // alighted_at 컬럼에 매핑한다.
    @Column(name = "alighted_at")
    private Instant alightedAt;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;
    // 항차를 옮겨도 여객 식별자는 유지하고 새 항차에 적용된 운임으로 갱신한다.
    public void replaceFare(Long fareId, long fareAmount) {
        this.fareId = fareId;
        this.fareAmount = fareAmount;
    }
}
