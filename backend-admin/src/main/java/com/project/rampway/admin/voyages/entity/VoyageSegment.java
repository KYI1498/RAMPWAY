package com.project.rampway.admin.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

// 인접 기항지 사이의 운항 구간과 예약 가능 상태 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "voyage_segments")
@DynamicInsert
@DynamicUpdate
public class VoyageSegment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "departure_stop_id")
    private Long departureStopId;

    @Column(name = "arrival_stop_id")
    private Long arrivalStopId;

    @Column(name = "segment_order")
    private Integer segmentOrder;

    @Column(name = "status", length = 20)
    private String status = "OPEN";

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "arrival_order", insertable = false, updatable = false)
    private Integer arrivalOrder;

    public VoyageSegment() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Long getDepartureStopId() {
        return departureStopId;
    }

    public void setDepartureStopId(Long departureStopId) {
        this.departureStopId = departureStopId;
    }

    public Long getArrivalStopId() {
        return arrivalStopId;
    }

    public void setArrivalStopId(Long arrivalStopId) {
        this.arrivalStopId = arrivalStopId;
    }

    public Integer getSegmentOrder() {
        return segmentOrder;
    }

    public void setSegmentOrder(Integer segmentOrder) {
        this.segmentOrder = segmentOrder;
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

    public Integer getArrivalOrder() {
        return arrivalOrder;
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
