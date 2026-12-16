package com.project.rampway.admin.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

// 예약 탑승객의 기본 정보와 실제 승선·하선 상태 및 시각을 저장한다.
@Entity
@Table(name = "passengers")
@DynamicInsert
@DynamicUpdate
public class Passenger {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reservation_id")
    private Long reservationId;

    @Column(name = "fare_id")
    private Long fareId;

    @Column(name = "name", length = 50)
    private String name;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "gender", length = 20)
    private String gender;

    @Column(name = "phone_number", length = 20)
    private String phoneNumber;

    @Column(name = "nationality", length = 50)
    private String nationality;

    @Column(name = "passenger_type", length = 20)
    private String passengerType;

    @Column(name = "estimated_weight_kg", precision = 12, scale = 3)
    private BigDecimal estimatedWeightKg;

    @Column(name = "fare_amount")
    private Long fareAmount;

    @Column(name = "ticket_number", length = 50)
    private String ticketNumber;

    @Column(name = "status", length = 20)
    private String status = "RESERVED";

    @Column(name = "boarded_at")
    private Instant boardedAt;

    @Column(name = "alighted_at")
    private Instant alightedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    public Passenger() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getReservationId() {
        return reservationId;
    }

    public void setReservationId(Long reservationId) {
        this.reservationId = reservationId;
    }

    public Long getFareId() {
        return fareId;
    }

    public void setFareId(Long fareId) {
        this.fareId = fareId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public LocalDate getBirthDate() {
        return birthDate;
    }

    public void setBirthDate(LocalDate birthDate) {
        this.birthDate = birthDate;
    }

    public String getGender() {
        return gender;
    }

    public void setGender(String gender) {
        this.gender = gender;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public void setPhoneNumber(String phoneNumber) {
        this.phoneNumber = phoneNumber;
    }

    public String getNationality() {
        return nationality;
    }

    public void setNationality(String nationality) {
        this.nationality = nationality;
    }

    public String getPassengerType() {
        return passengerType;
    }

    public void setPassengerType(String passengerType) {
        this.passengerType = passengerType;
    }

    public BigDecimal getEstimatedWeightKg() {
        return estimatedWeightKg;
    }

    public void setEstimatedWeightKg(BigDecimal estimatedWeightKg) {
        this.estimatedWeightKg = estimatedWeightKg;
    }

    public Long getFareAmount() {
        return fareAmount;
    }

    public void setFareAmount(Long fareAmount) {
        this.fareAmount = fareAmount;
    }

    public String getTicketNumber() {
        return ticketNumber;
    }

    public void setTicketNumber(String ticketNumber) {
        this.ticketNumber = ticketNumber;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getBoardedAt() {
        return boardedAt;
    }

    public void setBoardedAt(Instant boardedAt) {
        this.boardedAt = boardedAt;
    }

    public Instant getAlightedAt() {
        return alightedAt;
    }

    public void setAlightedAt(Instant alightedAt) {
        this.alightedAt = alightedAt;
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
