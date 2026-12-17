package com.project.rampway.fares.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.ports.entity.Port;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// fares 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "fares")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Fare {
    // JPA가 저장된 운임을 읽을 때 사용한다.
    protected Fare() {}

    // 신규 운임의 노선, 유형, 분류와 금액을 함께 설정한다.
    public Fare(Long departurePortId, Long arrivalPortId, String fareType, String category, long amount) {
        this.departurePortId = departurePortId;
        this.arrivalPortId = arrivalPortId;
        this.fareType = fareType;
        this.category = category;
        this.amount = amount;
        this.status = "ACTIVE";
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // departure_port_id 컬럼에 매핑한다.
    @Column(name = "departure_port_id", nullable = false)
    private Long departurePortId;

    // departure_port_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "departure_port_id", insertable = false, updatable = false)
    private Port departurePortIdReference;

    // arrival_port_id 컬럼에 매핑한다.
    @Column(name = "arrival_port_id", nullable = false)
    private Long arrivalPortId;

    // arrival_port_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arrival_port_id", insertable = false, updatable = false)
    private Port arrivalPortIdReference;

    // fare_type 컬럼에 매핑한다.
    @Column(name = "fare_type", nullable = false, length = 20)
    private String fareType;

    // category 컬럼에 매핑한다.
    @Column(name = "category", nullable = false, length = 30)
    private String category;

    // amount 컬럼에 매핑한다.
    @Column(name = "amount", nullable = false)
    private Long amount;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    public void setId(Long id) {
        this.id = id;
    }

    public void setDeparturePortId(Long departurePortId) {
        this.departurePortId = departurePortId;
    }

    public void setArrivalPortId(Long arrivalPortId) {
        this.arrivalPortId = arrivalPortId;
    }

    public void setFareType(String fareType) {
        this.fareType = fareType;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public void setAmount(Long amount) {
        this.amount = amount;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Fare createForAdmin() {
        var entity = new Fare();
        entity.status = "ACTIVE";
        return entity;
    }
}
