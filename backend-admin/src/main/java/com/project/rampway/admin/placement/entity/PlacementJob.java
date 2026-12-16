package com.project.rampway.admin.placement.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// AI 요청 입력·실행 방식·진행 상태와 요청·시작·종료 시각을 저장한다.
@Entity
@Table(name = "placement_jobs")
@DynamicInsert
@DynamicUpdate
public class PlacementJob {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "previous_plan_id")
    private Long previousPlanId;

    @Column(name = "requested_by")
    private Long requestedBy;

    @Column(name = "status", length = 20)
    private String status = "QUEUED";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "input_snapshot", columnDefinition = "jsonb")
    private JsonNode inputSnapshot;

    @Column(name = "rules_version", length = 50)
    private String rulesVersion;

    @Column(name = "error_code", length = 50)
    private String errorCode;

    @Column(name = "requested_at")
    private Instant requestedAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "execution_mode", length = 20)
    private String executionMode = "FINAL";

    @Column(name = "request_source", length = 10)
    private String requestSource = "STAFF";

    @Column(name = "request_key", length = 120)
    private String requestKey;

    public PlacementJob() {}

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

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Long getPreviousPlanId() {
        return previousPlanId;
    }

    public void setPreviousPlanId(Long previousPlanId) {
        this.previousPlanId = previousPlanId;
    }

    public Long getRequestedBy() {
        return requestedBy;
    }

    public void setRequestedBy(Long requestedBy) {
        this.requestedBy = requestedBy;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public JsonNode getInputSnapshot() {
        return inputSnapshot;
    }

    public void setInputSnapshot(JsonNode inputSnapshot) {
        this.inputSnapshot = inputSnapshot;
    }

    public String getRulesVersion() {
        return rulesVersion;
    }

    public void setRulesVersion(String rulesVersion) {
        this.rulesVersion = rulesVersion;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public void setRequestedAt(Instant requestedAt) {
        this.requestedAt = requestedAt;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
        this.finishedAt = finishedAt;
    }

    public String getExecutionMode() {
        return executionMode;
    }

    public void setExecutionMode(String executionMode) {
        this.executionMode = executionMode;
    }

    public String getRequestSource() {
        return requestSource;
    }

    public void setRequestSource(String requestSource) {
        this.requestSource = requestSource;
    }

    public String getRequestKey() {
        return requestKey;
    }

    public void setRequestKey(String requestKey) {
        this.requestKey = requestKey;
    }

    @PrePersist
    private void onCreate() {
        if (requestedAt == null) requestedAt = Instant.now().truncatedTo(MICROS);
    }
}
