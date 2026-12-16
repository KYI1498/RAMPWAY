package com.project.rampway.admin.fares.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

// 항구 구간별 승객·차량 운임 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "fares")
@DynamicInsert
@DynamicUpdate
public class Fare {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "departure_port_id")
    private Long departurePortId;

    @Column(name = "arrival_port_id")
    private Long arrivalPortId;

    @Column(name = "fare_type", length = 20)
    private String fareType;

    @Column(name = "category", length = 30)
    private String category;

    @Column(name = "amount")
    private Long amount;

    @Column(name = "status", length = 20)
    private String status = "ACTIVE";

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public Fare() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getDeparturePortId() {
        return departurePortId;
    }

    public void setDeparturePortId(Long departurePortId) {
        this.departurePortId = departurePortId;
    }

    public Long getArrivalPortId() {
        return arrivalPortId;
    }

    public void setArrivalPortId(Long arrivalPortId) {
        this.arrivalPortId = arrivalPortId;
    }

    public String getFareType() {
        return fareType;
    }

    public void setFareType(String fareType) {
        this.fareType = fareType;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public Long getAmount() {
        return amount;
    }

    public void setAmount(Long amount) {
        this.amount = amount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @PrePersist
    private void onCreate() {
        if (createdAt == null) createdAt = Instant.now().truncatedTo(MICROS);
    }

    @PreUpdate
    private void onUpdate() {
        updatedAt = Instant.now().truncatedTo(MICROS);
    }
}
