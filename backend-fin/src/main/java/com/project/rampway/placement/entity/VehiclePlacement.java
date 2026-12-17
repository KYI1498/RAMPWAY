package com.project.rampway.placement.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.vessels.entity.VesselDeck;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import java.math.BigDecimal;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// vehicle_placements 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "vehicle_placements")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class VehiclePlacement {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "placement_plan_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlacementPlan placementPlanIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_vehicle_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private ReservationVehicle reservationVehicleIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vessel_deck_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VesselDeck vesselDeckIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // placement_plan_id 컬럼에 매핑한다.
    @Column(name = "placement_plan_id", nullable = false)
    private Long placementPlanId;

    // reservation_vehicle_id 컬럼에 매핑한다.
    @Column(name = "reservation_vehicle_id", nullable = false)
    private Long reservationVehicleId;

    // vessel_deck_id 컬럼에 매핑한다.
    @Column(name = "vessel_deck_id", nullable = false)
    private Long vesselDeckId;

    // x_mm 컬럼에 매핑한다.
    @Column(name = "x_mm", nullable = false)
    private Integer xMm;

    // y_mm 컬럼에 매핑한다.
    @Column(name = "y_mm", nullable = false)
    private Integer yMm;

    // rotation_deg 컬럼에 매핑한다.
    @Column(name = "rotation_deg")
    private Integer rotationDeg = 0;

    // 기존에 다른 값으로 저장된 배치도 응답에서는 고정 각도를 사용한다.
    public Integer getRotationDeg() {
        return 0;
    }

    public void setRotationDeg(Integer ignored) {
        rotationDeg = 0;
    }

    @PrePersist
    @PreUpdate
    private void fixRotation() {
        rotationDeg = 0;
    }

    // length_mm 컬럼에 매핑한다.
    @Column(name = "length_mm", nullable = false)
    private Integer lengthMm;

    // width_mm 컬럼에 매핑한다.
    @Column(name = "width_mm", nullable = false)
    private Integer widthMm;

    // height_mm 컬럼에 매핑한다.
    @Column(name = "height_mm", nullable = false)
    private Integer heightMm;

    // weight_kg 컬럼에 매핑한다.
    @Column(name = "weight_kg", nullable = false, precision = 12, scale = 3)
    private BigDecimal weightKg;

    // loading_order 컬럼에 매핑한다.
    @Column(name = "loading_order")
    private Integer loadingOrder;

    // unloading_order 컬럼에 매핑한다.
    @Column(name = "unloading_order")
    private Integer unloadingOrder;

    // is_fixed 컬럼에 매핑한다.
    @Column(name = "is_fixed")
    private Boolean isFixed;

    // is_manually_modified 컬럼에 매핑한다.
    @Column(name = "is_manually_modified")
    private Boolean isManuallyModified;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // vessel_id 컬럼에 매핑한다.
    @Column(name = "vessel_id", nullable = false)
    private Long vesselId;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VehiclePlacement createForAdmin() {
        var entity = new VehiclePlacement();
        entity.rotationDeg = 0;
        entity.isFixed = false;
        entity.isManuallyModified = false;
        return entity;
    }
}
