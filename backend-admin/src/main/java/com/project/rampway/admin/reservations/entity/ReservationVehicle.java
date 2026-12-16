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

// 예약 시점 차량 제원과 접수·계근·선하선·실제 위치 등 현재 운영 상태를 저장한다.
@Entity
@Table(name = "reservation_vehicles")
@DynamicInsert
@DynamicUpdate
public class ReservationVehicle {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reservation_id")
    private Long reservationId;

    @Column(name = "vehicle_id")
    private Long vehicleId;

    @Column(name = "driver_passenger_id")
    private Long driverPassengerId;

    @Column(name = "fare_id")
    private Long fareId;

    @Column(name = "plate_number", length = 20)
    private String plateNumber;

    @Column(name = "vehicle_type", length = 30)
    private String vehicleType;

    @Column(name = "length_mm")
    private Integer lengthMm;

    @Column(name = "width_mm")
    private Integer widthMm;

    @Column(name = "height_mm")
    private Integer heightMm;

    @Column(name = "weight_kg", precision = 12, scale = 3)
    private BigDecimal weightKg;

    @Column(name = "actual_weight_kg", precision = 12, scale = 3)
    private BigDecimal actualWeightKg;

    @Column(name = "fare_amount")
    private Long fareAmount;

    @Column(name = "status", length = 20)
    private String status = "RESERVED";

    @Column(name = "spec_source", length = 20)
    private String specSource;

    @Column(name = "checked_in_at")
    private Instant checkedInAt;

    @Column(name = "loaded_at")
    private Instant loadedAt;

    @Column(name = "unloaded_at")
    private Instant unloadedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "booker_type", length = 10)
    private String bookerType = "MEMBER";

    @Column(name = "yard_state", length = 20)
    private String yardState;

    @Column(name = "yard_space_code", length = 50)
    private String yardSpaceCode;

    @Column(name = "scale_code", length = 50)
    private String scaleCode;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "actual_position", columnDefinition = "jsonb")
    private JsonNode actualPosition;

    @Column(name = "allocated_space_pool", length = 20)
    private String allocatedSpacePool;

    @Column(name = "whitelist_verified_at")
    private Instant whitelistVerifiedAt;

    @Column(name = "whitelist_vehicle_id")
    private Long whitelistVehicleId;

    @Column(name = "vehicle_model_id")
    private Long vehicleModelId;

    public ReservationVehicle() {}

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

    public Long getVehicleId() {
        return vehicleId;
    }

    public void setVehicleId(Long vehicleId) {
        this.vehicleId = vehicleId;
    }

    public Long getDriverPassengerId() {
        return driverPassengerId;
    }

    public void setDriverPassengerId(Long driverPassengerId) {
        this.driverPassengerId = driverPassengerId;
    }

    public Long getFareId() {
        return fareId;
    }

    public void setFareId(Long fareId) {
        this.fareId = fareId;
    }

    public String getPlateNumber() {
        return plateNumber;
    }

    public void setPlateNumber(String plateNumber) {
        this.plateNumber = plateNumber;
    }

    public String getVehicleType() {
        return vehicleType;
    }

    public void setVehicleType(String vehicleType) {
        this.vehicleType = vehicleType;
    }

    public Integer getLengthMm() {
        return lengthMm;
    }

    public void setLengthMm(Integer lengthMm) {
        this.lengthMm = lengthMm;
    }

    public Integer getWidthMm() {
        return widthMm;
    }

    public void setWidthMm(Integer widthMm) {
        this.widthMm = widthMm;
    }

    public Integer getHeightMm() {
        return heightMm;
    }

    public void setHeightMm(Integer heightMm) {
        this.heightMm = heightMm;
    }

    public BigDecimal getWeightKg() {
        return weightKg;
    }

    public void setWeightKg(BigDecimal weightKg) {
        this.weightKg = weightKg;
    }

    public BigDecimal getActualWeightKg() {
        return actualWeightKg;
    }

    public void setActualWeightKg(BigDecimal actualWeightKg) {
        this.actualWeightKg = actualWeightKg;
    }

    public Long getFareAmount() {
        return fareAmount;
    }

    public void setFareAmount(Long fareAmount) {
        this.fareAmount = fareAmount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getSpecSource() {
        return specSource;
    }

    public void setSpecSource(String specSource) {
        this.specSource = specSource;
    }

    public Instant getCheckedInAt() {
        return checkedInAt;
    }

    public void setCheckedInAt(Instant checkedInAt) {
        this.checkedInAt = checkedInAt;
    }

    public Instant getLoadedAt() {
        return loadedAt;
    }

    public void setLoadedAt(Instant loadedAt) {
        this.loadedAt = loadedAt;
    }

    public Instant getUnloadedAt() {
        return unloadedAt;
    }

    public void setUnloadedAt(Instant unloadedAt) {
        this.unloadedAt = unloadedAt;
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

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public String getBookerType() {
        return bookerType;
    }

    public void setBookerType(String bookerType) {
        this.bookerType = bookerType;
    }

    public String getYardState() {
        return yardState;
    }

    public void setYardState(String yardState) {
        this.yardState = yardState;
    }

    public String getYardSpaceCode() {
        return yardSpaceCode;
    }

    public void setYardSpaceCode(String yardSpaceCode) {
        this.yardSpaceCode = yardSpaceCode;
    }

    public String getScaleCode() {
        return scaleCode;
    }

    public void setScaleCode(String scaleCode) {
        this.scaleCode = scaleCode;
    }

    public JsonNode getActualPosition() {
        return actualPosition;
    }

    public void setActualPosition(JsonNode actualPosition) {
        this.actualPosition = actualPosition;
    }

    public String getAllocatedSpacePool() {
        return allocatedSpacePool;
    }

    public void setAllocatedSpacePool(String allocatedSpacePool) {
        this.allocatedSpacePool = allocatedSpacePool;
    }

    public Instant getWhitelistVerifiedAt() {
        return whitelistVerifiedAt;
    }

    public void setWhitelistVerifiedAt(Instant whitelistVerifiedAt) {
        this.whitelistVerifiedAt = whitelistVerifiedAt;
    }

    public Long getWhitelistVehicleId() {
        return whitelistVehicleId;
    }

    public void setWhitelistVehicleId(Long whitelistVehicleId) {
        this.whitelistVehicleId = whitelistVehicleId;
    }

    public Long getVehicleModelId() {
        return vehicleModelId;
    }

    public void setVehicleModelId(Long vehicleModelId) {
        this.vehicleModelId = vehicleModelId;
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
