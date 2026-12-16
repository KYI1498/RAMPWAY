package com.project.rampway.admin.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;

// 운항 일정·선박·진행 상태 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "voyages")
@DynamicInsert
@DynamicUpdate
public class Voyage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "vessel_id")
    private Long vesselId;

    @Column(name = "voyage_number", length = 50)
    private String voyageNumber;

    @Column(name = "operation_date")
    private LocalDate operationDate;

    @Column(name = "scheduled_departure_at")
    private Instant scheduledDepartureAt;

    @Column(name = "scheduled_arrival_at")
    private Instant scheduledArrivalAt;

    @Column(name = "actual_departure_at")
    private Instant actualDepartureAt;

    @Column(name = "actual_arrival_at")
    private Instant actualArrivalAt;

    @Column(name = "status", length = 30)
    private String status = "SCHEDULED";

    @Column(name = "status_reason")
    private String statusReason;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "online_booking_closes_at")
    private Instant onlineBookingClosesAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "vehicle_space_policy_snapshot", columnDefinition = "jsonb")
    private JsonNode vehicleSpacePolicySnapshot;

    public Voyage() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getVesselId() {
        return vesselId;
    }

    public void setVesselId(Long vesselId) {
        this.vesselId = vesselId;
    }

    public String getVoyageNumber() {
        return voyageNumber;
    }

    public void setVoyageNumber(String voyageNumber) {
        this.voyageNumber = voyageNumber;
    }

    public LocalDate getOperationDate() {
        return operationDate;
    }

    public void setOperationDate(LocalDate operationDate) {
        this.operationDate = operationDate;
    }

    public Instant getScheduledDepartureAt() {
        return scheduledDepartureAt;
    }

    public void setScheduledDepartureAt(Instant scheduledDepartureAt) {
        this.scheduledDepartureAt = scheduledDepartureAt;
    }

    public Instant getScheduledArrivalAt() {
        return scheduledArrivalAt;
    }

    public void setScheduledArrivalAt(Instant scheduledArrivalAt) {
        this.scheduledArrivalAt = scheduledArrivalAt;
    }

    public Instant getActualDepartureAt() {
        return actualDepartureAt;
    }

    public void setActualDepartureAt(Instant actualDepartureAt) {
        this.actualDepartureAt = actualDepartureAt;
    }

    public Instant getActualArrivalAt() {
        return actualArrivalAt;
    }

    public void setActualArrivalAt(Instant actualArrivalAt) {
        this.actualArrivalAt = actualArrivalAt;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getStatusReason() {
        return statusReason;
    }

    public void setStatusReason(String statusReason) {
        this.statusReason = statusReason;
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

    public Instant getOnlineBookingClosesAt() {
        return onlineBookingClosesAt;
    }

    public void setOnlineBookingClosesAt(Instant onlineBookingClosesAt) {
        this.onlineBookingClosesAt = onlineBookingClosesAt;
    }

    public JsonNode getVehicleSpacePolicySnapshot() {
        return vehicleSpacePolicySnapshot;
    }

    public void setVehicleSpacePolicySnapshot(JsonNode vehicleSpacePolicySnapshot) {
        this.vehicleSpacePolicySnapshot = vehicleSpacePolicySnapshot;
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
