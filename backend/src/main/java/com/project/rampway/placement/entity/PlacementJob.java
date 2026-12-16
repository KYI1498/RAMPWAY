package com.project.rampway.placement.entity;

import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

// placement_jobs 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "placement_jobs")
@DynamicInsert
@Getter
@Setter
public class PlacementJob {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop voyageStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_plan_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private PlacementPlan previousPlanIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // previous_plan_id 컬럼에 매핑한다.
    @Column(name = "previous_plan_id")
    private Long previousPlanId;

    // requested_by 컬럼에 매핑한다.
    @Column(name = "requested_by")
    private Long requestedBy;

    // requested_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by", insertable = false, updatable = false)
    private Member requestedByReference;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // input_snapshot 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", nullable = false, columnDefinition = "jsonb")
    private JsonNode inputSnapshot;

    // rules_version 컬럼에 매핑한다.
    @Column(name = "rules_version", nullable = false, length = 50)
    private String rulesVersion;

    // error_code 컬럼에 매핑한다.
    @Column(name = "error_code", length = 50)
    private String errorCode;

    // requested_at 컬럼에 매핑한다.
    @Column(name = "requested_at")
    private Instant requestedAt;

    // started_at 컬럼에 매핑한다.
    @Column(name = "started_at")
    private Instant startedAt;

    // finished_at 컬럼에 매핑한다.
    @Column(name = "finished_at")
    private Instant finishedAt;

    // execution_mode 컬럼에 매핑한다.
    @Column(name = "execution_mode", length = 20)
    private String executionMode;
}
