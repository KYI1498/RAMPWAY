package com.project.rampway.admin.placement.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;

// 배치안의 차량별 갑판·좌표·회전·승하선 순서와 고정 여부를 저장한다.
@Entity
@Table(name = "vehicle_placements")
@DynamicInsert
@DynamicUpdate
public class VehiclePlacement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "placement_plan_id")
    private Long placementPlanId;

    @Column(name = "reservation_vehicle_id")
    private Long reservationVehicleId;

    @Column(name = "vessel_deck_id")
    private Long vesselDeckId;

    @Column(name = "x_mm")
    private Integer xMm;

    @Column(name = "y_mm")
    private Integer yMm;

    @Column(name = "rotation_deg")
    private Integer rotationDeg = 0;

    @Column(name = "length_mm")
    private Integer lengthMm;

    @Column(name = "width_mm")
    private Integer widthMm;

    @Column(name = "height_mm")
    private Integer heightMm;

    @Column(name = "weight_kg", precision = 12, scale = 3)
    private BigDecimal weightKg;

    @Column(name = "loading_order")
    private Integer loadingOrder;

    @Column(name = "unloading_order")
    private Integer unloadingOrder;

    @Column(name = "is_fixed")
    private Boolean isFixed = false;

    @Column(name = "is_manually_modified")
    private Boolean isManuallyModified = false;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "vessel_id")
    private Long vesselId;

    public VehiclePlacement() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getPlacementPlanId() {
        return placementPlanId;
    }

    public void setPlacementPlanId(Long placementPlanId) {
        this.placementPlanId = placementPlanId;
    }

    public Long getReservationVehicleId() {
        return reservationVehicleId;
    }

    public void setReservationVehicleId(Long reservationVehicleId) {
        this.reservationVehicleId = reservationVehicleId;
    }

    public Long getVesselDeckId() {
        return vesselDeckId;
    }

    public void setVesselDeckId(Long vesselDeckId) {
        this.vesselDeckId = vesselDeckId;
    }

    @com.fasterxml.jackson.annotation.JsonProperty("xMm")
    public Integer getXMm() {
        return xMm;
    }

    @com.fasterxml.jackson.annotation.JsonProperty("xMm")
    public void setXMm(Integer xMm) {
        this.xMm = xMm;
    }

    @com.fasterxml.jackson.annotation.JsonProperty("yMm")
    public Integer getYMm() {
        return yMm;
    }

    @com.fasterxml.jackson.annotation.JsonProperty("yMm")
    public void setYMm(Integer yMm) {
        this.yMm = yMm;
    }

    public Integer getRotationDeg() {
        return rotationDeg;
    }

    public void setRotationDeg(Integer rotationDeg) {
        this.rotationDeg = rotationDeg;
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

    public Integer getLoadingOrder() {
        return loadingOrder;
    }

    public void setLoadingOrder(Integer loadingOrder) {
        this.loadingOrder = loadingOrder;
    }

    public Integer getUnloadingOrder() {
        return unloadingOrder;
    }

    public void setUnloadingOrder(Integer unloadingOrder) {
        this.unloadingOrder = unloadingOrder;
    }

    public Boolean getIsFixed() {
        return isFixed;
    }

    public void setIsFixed(Boolean isFixed) {
        this.isFixed = isFixed;
    }

    public Boolean getIsManuallyModified() {
        return isManuallyModified;
    }

    public void setIsManuallyModified(Boolean isManuallyModified) {
        this.isManuallyModified = isManuallyModified;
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

    public Long getVesselId() {
        return vesselId;
    }

    public void setVesselId(Long vesselId) {
        this.vesselId = vesselId;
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
