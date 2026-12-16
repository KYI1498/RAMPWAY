package com.project.rampway.admin.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

// 승객의 실제 승선·하선 처리와 작업 관리자·기항지·시각을 보존한다.
@Entity
@Table(name = "passenger_events")
@DynamicInsert
@DynamicUpdate
public class PassengerEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "passenger_id")
    private Long passengerId;

    @Column(name = "reservation_id")
    private Long reservationId;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "event_type", length = 20)
    private String eventType;

    @Column(name = "occurred_at")
    private Instant occurredAt;

    public PassengerEvent() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPassengerId() {
        return passengerId;
    }

    public void setPassengerId(Long passengerId) {
        this.passengerId = passengerId;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public void setReservationId(Long reservationId) {
        this.reservationId = reservationId;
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

    public Instant getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
    }

    @PrePersist
    private void onCreate() {
        if (occurredAt == null) occurredAt = Instant.now().truncatedTo(MICROS);
    }
}
