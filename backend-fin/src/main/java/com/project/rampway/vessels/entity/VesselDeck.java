package com.project.rampway.vessels.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// vessel_decks 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "vessel_decks")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class VesselDeck {
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // vessel_id 컬럼에 매핑한다.
    @Column(name = "vessel_id", nullable = false)
    private Long vesselId;

    // vessel_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vessel_id", insertable = false, updatable = false)
    private Vessel vesselIdReference;

    // deck_name 컬럼에 매핑한다.
    @Column(name = "deck_name", nullable = false, length = 50)
    private String deckName;

    // deck_level 컬럼에 매핑한다.
    @Column(name = "deck_level")
    private Integer deckLevel;

    // length_mm 컬럼에 매핑한다.
    @Column(name = "length_mm", nullable = false)
    private Integer lengthMm;

    // width_mm 컬럼에 매핑한다.
    @Column(name = "width_mm", nullable = false)
    private Integer widthMm;

    // height_mm 컬럼에 매핑한다.
    @Column(name = "height_mm", nullable = false)
    private Integer heightMm;

    // max_weight_kg 컬럼에 매핑한다.
    @Column(name = "max_weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal maxWeightKg;

    // layout_data 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "layout_data", columnDefinition = "jsonb")
    private JsonNode layoutData;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @Column(name = "usable_vehicle_area_mm2")
    private Long usableVehicleAreaMm2;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "protected_vehicle_zones", columnDefinition = "jsonb")
    private JsonNode protectedVehicleZones =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    public void setUsableVehicleAreaMm2(Long usableVehicleAreaMm2) {
        this.usableVehicleAreaMm2 = usableVehicleAreaMm2;
    }

    public void setProtectedVehicleZones(JsonNode protectedVehicleZones) {
        this.protectedVehicleZones = protectedVehicleZones;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VesselDeck createForAdmin() {
        var entity = new VesselDeck();
        entity.deckLevel = 1;
        entity.status = "ACTIVE";
        entity.protectedVehicleZones = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        return entity;
    }
}
