package com.project.rampway.admin.vessels.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.math.BigDecimal;
import java.time.Instant;

// 선박 제원·적재 한도 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "vessels")
@DynamicInsert
@DynamicUpdate
public class Vessel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "vessel_code", length = 30)
    private String vesselCode;

    @Column(name = "name", length = 100)
    private String name;

    @Column(name = "registration_number", length = 50)
    private String registrationNumber;

    @Column(name = "vessel_type", length = 30)
    private String vesselType;

    @Column(name = "operator_name", length = 100)
    private String operatorName;

    @Column(name = "length_mm")
    private Integer lengthMm;

    @Column(name = "width_mm")
    private Integer widthMm;

    @Column(name = "gross_tonnage", precision = 12, scale = 3)
    private BigDecimal grossTonnage;

    @Column(name = "max_passengers")
    private Integer maxPassengers;

    @Column(name = "max_vehicles")
    private Integer maxVehicles;

    @Column(name = "max_vehicle_weight_kg", precision = 12, scale = 3)
    private BigDecimal maxVehicleWeightKg;

    @Column(name = "max_total_load_kg", precision = 12, scale = 3)
    private BigDecimal maxTotalLoadKg;

    @Column(name = "description")
    private String description;

    @Column(name = "image_url")
    private String imageUrl;

    @Column(name = "status", length = 20)
    private String status = "ACTIVE";

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "online_weight_ratio", precision = 5, scale = 4)
    private BigDecimal onlineWeightRatio = new BigDecimal("0");

    public Vessel() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getVesselCode() {
        return vesselCode;
    }

    public void setVesselCode(String vesselCode) {
        this.vesselCode = vesselCode;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRegistrationNumber() {
        return registrationNumber;
    }

    public void setRegistrationNumber(String registrationNumber) {
        this.registrationNumber = registrationNumber;
    }

    public String getVesselType() {
        return vesselType;
    }

    public void setVesselType(String vesselType) {
        this.vesselType = vesselType;
    }

    public String getOperatorName() {
        return operatorName;
    }

    public void setOperatorName(String operatorName) {
        this.operatorName = operatorName;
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

    public BigDecimal getGrossTonnage() {
        return grossTonnage;
    }

    public void setGrossTonnage(BigDecimal grossTonnage) {
        this.grossTonnage = grossTonnage;
    }

    public Integer getMaxPassengers() {
        return maxPassengers;
    }

    public void setMaxPassengers(Integer maxPassengers) {
        this.maxPassengers = maxPassengers;
    }

    public Integer getMaxVehicles() {
        return maxVehicles;
    }

    public void setMaxVehicles(Integer maxVehicles) {
        this.maxVehicles = maxVehicles;
    }

    public BigDecimal getMaxVehicleWeightKg() {
        return maxVehicleWeightKg;
    }

    public void setMaxVehicleWeightKg(BigDecimal maxVehicleWeightKg) {
        this.maxVehicleWeightKg = maxVehicleWeightKg;
    }

    public BigDecimal getMaxTotalLoadKg() {
        return maxTotalLoadKg;
    }

    public void setMaxTotalLoadKg(BigDecimal maxTotalLoadKg) {
        this.maxTotalLoadKg = maxTotalLoadKg;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getImageUrl() {
        return imageUrl;
    }

    public void setImageUrl(String imageUrl) {
        this.imageUrl = imageUrl;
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

    public BigDecimal getOnlineWeightRatio() {
        return onlineWeightRatio;
    }

    public void setOnlineWeightRatio(BigDecimal onlineWeightRatio) {
        this.onlineWeightRatio = onlineWeightRatio;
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
