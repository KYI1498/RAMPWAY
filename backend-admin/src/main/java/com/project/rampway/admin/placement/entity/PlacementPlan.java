package com.project.rampway.admin.placement.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;

// 기항지별 배치 버전·입력 스냅샷·검증 결과와 승인·반려 정보를 저장한다.
@Entity
@Table(name = "placement_plans")
@DynamicInsert
@DynamicUpdate
public class PlacementPlan {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "previous_plan_id")
    private Long previousPlanId;

    @Column(name = "version")
    private Integer version = 1;

    @Column(name = "plan_type", length = 20)
    private String planType = "AUTO";

    @Column(name = "algorithm_version", length = 50)
    private String algorithmVersion;

    @Column(name = "status", length = 20)
    private String status = "DRAFT";

    @Column(name = "total_vehicle_count")
    private Integer totalVehicleCount = 0;

    @Column(name = "total_vehicle_weight_kg", precision = 12, scale = 3)
    private BigDecimal totalVehicleWeightKg = new BigDecimal("0");

    @Column(name = "utilization_rate", precision = 5, scale = 2)
    private BigDecimal utilizationRate;

    @Column(name = "score", precision = 10, scale = 4)
    private BigDecimal score;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", columnDefinition = "jsonb")
    private JsonNode inputSnapshot;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "validation_result", columnDefinition = "jsonb")
    private JsonNode validationResult;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "approved_by")
    private Long approvedBy;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "change_reason")
    private String changeReason;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "vessel_id")
    private Long vesselId;

    @Column(name = "job_id")
    private Long jobId;

    @Column(name = "revision")
    private Integer revision = 1;

    @Column(name = "rejected_by")
    private Long rejectedBy;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Column(name = "execution_mode", length = 20)
    private String executionMode = "FINAL";

    @Column(name = "candidate_rank")
    private Short candidateRank;

    public PlacementPlan() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getVoyageStopId() {
        return voyageStopId;
    }

    public void setVoyageStopId(Long voyageStopId) {
        this.voyageStopId = voyageStopId;
    }

    public Long getPreviousPlanId() {
        return previousPlanId;
    }

    public void setPreviousPlanId(Long previousPlanId) {
        this.previousPlanId = previousPlanId;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getPlanType() {
        return planType;
    }

    public void setPlanType(String planType) {
        this.planType = planType;
    }

    public String getAlgorithmVersion() {
        return algorithmVersion;
    }

    public void setAlgorithmVersion(String algorithmVersion) {
        this.algorithmVersion = algorithmVersion;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getTotalVehicleCount() {
        return totalVehicleCount;
    }

    public void setTotalVehicleCount(Integer totalVehicleCount) {
        this.totalVehicleCount = totalVehicleCount;
    }

    public BigDecimal getTotalVehicleWeightKg() {
        return totalVehicleWeightKg;
    }

    public void setTotalVehicleWeightKg(BigDecimal totalVehicleWeightKg) {
        this.totalVehicleWeightKg = totalVehicleWeightKg;
    }

    public BigDecimal getUtilizationRate() {
        return utilizationRate;
    }

    public void setUtilizationRate(BigDecimal utilizationRate) {
        this.utilizationRate = utilizationRate;
    }

    public BigDecimal getScore() {
        return score;
    }

    public void setScore(BigDecimal score) {
        this.score = score;
    }

    public JsonNode getInputSnapshot() {
        return inputSnapshot;
    }

    public void setInputSnapshot(JsonNode inputSnapshot) {
        this.inputSnapshot = inputSnapshot;
    }

    public JsonNode getValidationResult() {
        return validationResult;
    }

    public void setValidationResult(JsonNode validationResult) {
        this.validationResult = validationResult;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public Long getApprovedBy() {
        return approvedBy;
    }

    public void setApprovedBy(Long approvedBy) {
        this.approvedBy = approvedBy;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }

    public String getChangeReason() {
        return changeReason;
    }

    public void setChangeReason(String changeReason) {
        this.changeReason = changeReason;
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

    public Long getJobId() {
        return jobId;
    }

    public void setJobId(Long jobId) {
        this.jobId = jobId;
    }

    public Integer getRevision() {
        return revision;
    }

    public void setRevision(Integer revision) {
        this.revision = revision;
    }

    public Long getRejectedBy() {
        return rejectedBy;
    }

    public void setRejectedBy(Long rejectedBy) {
        this.rejectedBy = rejectedBy;
    }

    public Instant getRejectedAt() {
        return rejectedAt;
    }

    public void setRejectedAt(Instant rejectedAt) {
        this.rejectedAt = rejectedAt;
    }

    public String getRejectionReason() {
        return rejectionReason;
    }

    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }

    public String getExecutionMode() {
        return executionMode;
    }

    public void setExecutionMode(String executionMode) {
        this.executionMode = executionMode;
    }

    public Short getCandidateRank() {
        return candidateRank;
    }

    public void setCandidateRank(Short candidateRank) {
        this.candidateRank = candidateRank;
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
