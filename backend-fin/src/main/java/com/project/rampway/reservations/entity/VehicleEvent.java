package com.project.rampway.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.plates.entity.PlateLog;
import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import java.math.BigDecimal;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// vehicle_events 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "vehicle_events")
@DynamicInsert
@Getter
@Setter
public class VehicleEvent {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_vehicle_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private ReservationVehicle reservationVehicleIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop voyageStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "plate_log_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlateLog plateLogIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "placement_plan_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlacementPlan placementPlanIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // reservation_vehicle_id 컬럼에 매핑한다.
    @Column(name = "reservation_vehicle_id", nullable = false)
    private Long reservationVehicleId;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // actor_id 컬럼에 매핑한다.
    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    // actor_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", insertable = false, updatable = false)
    private Member actorIdReference;

    // event_type 컬럼에 매핑한다.
    @Column(name = "event_type", nullable = false, length = 20)
    private String eventType;

    // plate_log_id 컬럼에 매핑한다.
    @Column(name = "plate_log_id")
    private Long plateLogId;

    // placement_plan_id 컬럼에 매핑한다.
    @Column(name = "placement_plan_id")
    private Long placementPlanId;

    // measured_weight_kg 컬럼에 매핑한다.
    @Column(name = "measured_weight_kg", precision = 12, scale = 3)
    private BigDecimal measuredWeightKg;

    // idempotency_key 컬럼에 매핑한다.
    @Column(name = "idempotency_key", nullable = false, unique = true, length = 100)
    private String idempotencyKey;

    // occurred_at 컬럼에 매핑한다.
    @Column(name = "occurred_at")
    private Instant occurredAt;

    // details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "details", columnDefinition = "jsonb")
    private JsonNode details;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VehicleEvent createForAdmin() {
        var entity = new VehicleEvent();
        entity.details = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        return entity;
    }

    @PrePersist
    private void onCreate() {
        if (occurredAt == null) occurredAt = Instant.now().truncatedTo(MICROS);
    }
}
