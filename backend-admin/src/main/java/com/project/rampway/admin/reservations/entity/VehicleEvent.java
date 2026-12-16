package com.project.rampway.admin.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

// 차량 접수·계근·입출차·선하선·좌표 변경의 작업자·요청 키·발생 시각을 보존한다.
@Entity
@Table(name = "vehicle_events")
@DynamicInsert
@DynamicUpdate
public class VehicleEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "event_type", length = 20)
    private String eventType;

    @Column(name = "plate_log_id")
    private Long plateLogId;

    @Column(name = "placement_plan_id")
    private Long placementPlanId;

    @Column(name = "measured_weight_kg", precision = 12, scale = 3)
    private BigDecimal measuredWeightKg;

    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private JsonNode details = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    public VehicleEvent() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getReservationVehicleId() {
        return reservationVehicleId;
    }

    public void setReservationVehicleId(Long reservationVehicleId) {
        this.reservationVehicleId = reservationVehicleId;
    }

    public Long getVoyageStopId() {
        return voyageStopId;
    }

    public void setVoyageStopId(Long voyageStopId) {
        this.voyageStopId = voyageStopId;
    }

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public Long getPlateLogId() {
        return plateLogId;
    }

    public void setPlateLogId(Long plateLogId) {
        this.plateLogId = plateLogId;
    }

    public Long getPlacementPlanId() {
        return placementPlanId;
    }

    public void setPlacementPlanId(Long placementPlanId) {
        this.placementPlanId = placementPlanId;
    }

    public BigDecimal getMeasuredWeightKg() {
        return measuredWeightKg;
    }

    public void setMeasuredWeightKg(BigDecimal measuredWeightKg) {
        this.measuredWeightKg = measuredWeightKg;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    public JsonNode getDetails() {
        return details;
    }

    public void setDetails(JsonNode details) {
        this.details = details;
    }

    @PrePersist
    private void onCreate() {
        if (occurredAt == null) occurredAt = Instant.now().truncatedTo(MICROS);
    }
}
