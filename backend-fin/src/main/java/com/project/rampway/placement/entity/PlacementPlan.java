package com.project.rampway.placement.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.voyages.entity.Voyage;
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
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// placement_plans 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "placement_plans")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class PlacementPlan {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop voyageStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Voyage voyageIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_plan_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlacementPlan previousPlanIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "job_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlacementJob jobIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // previous_plan_id 컬럼에 매핑한다.
    @Column(name = "previous_plan_id")
    private Long previousPlanId;

    // version 컬럼에 매핑한다.
    @Column(name = "version")
    private Integer version;

    // plan_type 컬럼에 매핑한다.
    @Column(name = "plan_type", length = 20)
    private String planType;

    // algorithm_version 컬럼에 매핑한다.
    @Column(name = "algorithm_version", length = 50)
    private String algorithmVersion;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // total_vehicle_count 컬럼에 매핑한다.
    @Column(name = "total_vehicle_count")
    private Integer totalVehicleCount;

    // total_vehicle_weight_kg 컬럼에 매핑한다.
    @Column(name = "total_vehicle_weight_kg", precision = 12, scale = 3)
    private BigDecimal totalVehicleWeightKg;

    // utilization_rate 컬럼에 매핑한다.
    @Column(name = "utilization_rate", precision = 5, scale = 2)
    private BigDecimal utilizationRate;

    // score 컬럼에 매핑한다.
    @Column(name = "score", precision = 10, scale = 4)
    private BigDecimal score;

    // input_snapshot 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", nullable = false, columnDefinition = "jsonb")
    private JsonNode inputSnapshot;

    // validation_result 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_result", columnDefinition = "jsonb")
    private JsonNode validationResult;

    // created_by 컬럼에 매핑한다.
    @Column(name = "created_by")
    private Long createdBy;

    // created_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", insertable = false, updatable = false)
    private Member createdByReference;

    // approved_by 컬럼에 매핑한다.
    @Column(name = "approved_by")
    private Long approvedBy;

    // approved_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "approved_by", insertable = false, updatable = false)
    private Member approvedByReference;

    // approved_at 컬럼에 매핑한다.
    @Column(name = "approved_at")
    private Instant approvedAt;

    // change_reason 컬럼에 매핑한다.
    @Column(name = "change_reason", columnDefinition = "text")
    private String changeReason;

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

    // job_id 컬럼에 매핑한다.
    @Column(name = "job_id")
    private Long jobId;

    // revision 컬럼에 매핑한다.
    @Column(name = "revision")
    private Integer revision;

    // rejected_by 컬럼에 매핑한다.
    @Column(name = "rejected_by")
    private Long rejectedBy;

    // rejected_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "rejected_by", insertable = false, updatable = false)
    private Member rejectedByReference;

    // rejected_at 컬럼에 매핑한다.
    @Column(name = "rejected_at")
    private Instant rejectedAt;

    // rejection_reason 컬럼에 매핑한다.
    @Column(name = "rejection_reason", columnDefinition = "text")
    private String rejectionReason;

    // execution_mode 컬럼에 매핑한다.
    @Column(name = "execution_mode", length = 20)
    private String executionMode;

    // candidate_rank 컬럼에 매핑한다.
    @Column(name = "candidate_rank")
    private Short candidateRank;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static PlacementPlan createForAdmin() {
        var entity = new PlacementPlan();
        entity.version = 1;
        entity.planType = "AUTO";
        entity.status = "DRAFT";
        entity.totalVehicleCount = 0;
        entity.totalVehicleWeightKg = new BigDecimal("0");
        entity.revision = 1;
        entity.executionMode = "FINAL";
        return entity;
    }
}
