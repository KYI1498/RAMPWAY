package com.project.rampway.admin.vessels.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

// 갑판 크기·높이·중량 한도·구조 정보를 기존 DB 테이블에 연결한다.
@Entity
@Table(name = "vessel_decks")
@DynamicInsert
@DynamicUpdate
public class VesselDeck {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "vessel_id")
    private Long vesselId;

    @Column(name = "deck_name", length = 50)
    private String deckName;

    @Column(name = "deck_level")
    private Integer deckLevel = 1;

    @Column(name = "length_mm")
    private Integer lengthMm;

    @Column(name = "width_mm")
    private Integer widthMm;

    @Column(name = "height_mm")
    private Integer heightMm;

    @Column(name = "max_weight_kg", precision = 12, scale = 3)
    private BigDecimal maxWeightKg;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "layout_data", columnDefinition = "jsonb")
    private JsonNode layoutData;

    @Column(name = "status", length = 20)
    private String status = "ACTIVE";

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "usable_vehicle_area_mm2")
    private Long usableVehicleAreaMm2;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "protected_vehicle_zones", columnDefinition = "jsonb")
    private JsonNode protectedVehicleZones =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    public VesselDeck() {}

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

    public String getDeckName() {
        return deckName;
    }

    public void setDeckName(String deckName) {
        this.deckName = deckName;
    }

    public Integer getDeckLevel() {
        return deckLevel;
    }

    public void setDeckLevel(Integer deckLevel) {
        this.deckLevel = deckLevel;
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

    public BigDecimal getMaxWeightKg() {
        return maxWeightKg;
    }

    public void setMaxWeightKg(BigDecimal maxWeightKg) {
        this.maxWeightKg = maxWeightKg;
    }

    public JsonNode getLayoutData() {
        return layoutData;
    }

    public void setLayoutData(JsonNode layoutData) {
        this.layoutData = layoutData;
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

    public Long getUsableVehicleAreaMm2() {
        return usableVehicleAreaMm2;
    }

    public void setUsableVehicleAreaMm2(Long usableVehicleAreaMm2) {
        this.usableVehicleAreaMm2 = usableVehicleAreaMm2;
    }

    public JsonNode getProtectedVehicleZones() {
        return protectedVehicleZones;
    }

    public void setProtectedVehicleZones(JsonNode protectedVehicleZones) {
        this.protectedVehicleZones = protectedVehicleZones;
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
