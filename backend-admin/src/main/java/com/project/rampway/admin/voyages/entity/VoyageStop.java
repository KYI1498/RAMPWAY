package com.project.rampway.admin.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// 기항지 순서·승하선 허용·마감·실제 입출항 시각 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "voyage_stops")
@DynamicInsert
@DynamicUpdate
public class VoyageStop {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "port_id")
    private Long portId;

    @Column(name = "stop_order")
    private Integer stopOrder;

    @Column(name = "scheduled_arrival_at")
    private Instant scheduledArrivalAt;

    @Column(name = "scheduled_departure_at")
    private Instant scheduledDepartureAt;

    @Column(name = "actual_arrival_at")
    private Instant actualArrivalAt;

    @Column(name = "actual_departure_at")
    private Instant actualDepartureAt;

    @Column(name = "boarding_allowed")
    private Boolean boardingAllowed = true;

    @Column(name = "alighting_allowed")
    private Boolean alightingAllowed = true;

    @Column(name = "reservation_deadline_at")
    private Instant reservationDeadlineAt;

    @Column(name = "boarding_deadline_at")
    private Instant boardingDeadlineAt;

    @Column(name = "status", length = 20)
    private String status = "SCHEDULED";

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deadline_overrides", columnDefinition = "jsonb")
    private JsonNode deadlineOverrides =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    public VoyageStop() {}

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

    public Long getPortId() {
        return portId;
    }

    public void setPortId(Long portId) {
        this.portId = portId;
    }

    public Integer getStopOrder() {
        return stopOrder;
    }

    public void setStopOrder(Integer stopOrder) {
        this.stopOrder = stopOrder;
    }

    public Instant getScheduledArrivalAt() {
        return scheduledArrivalAt;
    }

    public void setScheduledArrivalAt(Instant scheduledArrivalAt) {
        this.scheduledArrivalAt = scheduledArrivalAt;
    }

    public Instant getScheduledDepartureAt() {
        return scheduledDepartureAt;
    }

    public void setScheduledDepartureAt(Instant scheduledDepartureAt) {
        this.scheduledDepartureAt = scheduledDepartureAt;
    }

    public Instant getActualArrivalAt() {
        return actualArrivalAt;
    }

    public void setActualArrivalAt(Instant actualArrivalAt) {
        this.actualArrivalAt = actualArrivalAt;
    }

    public Instant getActualDepartureAt() {
        return actualDepartureAt;
    }

    public void setActualDepartureAt(Instant actualDepartureAt) {
        this.actualDepartureAt = actualDepartureAt;
    }

    public Boolean getBoardingAllowed() {
        return boardingAllowed;
    }

    public void setBoardingAllowed(Boolean boardingAllowed) {
        this.boardingAllowed = boardingAllowed;
    }

    public Boolean getAlightingAllowed() {
        return alightingAllowed;
    }

    public void setAlightingAllowed(Boolean alightingAllowed) {
        this.alightingAllowed = alightingAllowed;
    }

    public Instant getReservationDeadlineAt() {
        return reservationDeadlineAt;
    }

    public void setReservationDeadlineAt(Instant reservationDeadlineAt) {
        this.reservationDeadlineAt = reservationDeadlineAt;
    }

    public Instant getBoardingDeadlineAt() {
        return boardingDeadlineAt;
    }

    public void setBoardingDeadlineAt(Instant boardingDeadlineAt) {
        this.boardingDeadlineAt = boardingDeadlineAt;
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

    public JsonNode getDeadlineOverrides() {
        return deadlineOverrides;
    }

    public void setDeadlineOverrides(JsonNode deadlineOverrides) {
        this.deadlineOverrides = deadlineOverrides;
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
