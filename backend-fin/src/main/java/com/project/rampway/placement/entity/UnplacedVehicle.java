package com.project.rampway.placement.entity;

import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.reservations.entity.ReservationVehicle;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.io.Serializable;

// unplaced_vehicles 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "unplaced_vehicles")
@DynamicInsert
@Getter
@Setter
@IdClass(UnplacedVehicle.Key.class)
public class UnplacedVehicle {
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

    // placement_plan_id 컬럼에 매핑한다.
    @Id
    @Column(name = "placement_plan_id", nullable = false)
    private Long placementPlanId;

    // reservation_vehicle_id 컬럼에 매핑한다.
    @Id
    @Column(name = "reservation_vehicle_id", nullable = false)
    private Long reservationVehicleId;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // reason_code 컬럼에 매핑한다.
    @Column(name = "reason_code", nullable = false, length = 50)
    private String reasonCode;

    // details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private JsonNode details;

    // SQL에 선언된 복합 기본 키의 구성이다.
    public record Key(Long placementPlanId, Long reservationVehicleId) implements Serializable {}

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static UnplacedVehicle createForAdmin() {
        var entity = new UnplacedVehicle();
        return entity;
    }
}
