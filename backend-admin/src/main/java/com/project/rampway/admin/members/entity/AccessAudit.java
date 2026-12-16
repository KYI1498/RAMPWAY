package com.project.rampway.admin.members.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// 회원 역할·상태·담당 배정 변경의 작업자와 변경 전후 값을 보존한다.
@Entity
@Table(name = "access_audits")
@DynamicInsert
@DynamicUpdate
public class AccessAudit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "actor_id")
    private Long actorId;

    @Column(name = "target_member_id")
    private Long targetMemberId;

    @Column(name = "action", length = 30)
    private String action;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_value", columnDefinition = "jsonb")
    private JsonNode beforeValue =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_value", columnDefinition = "jsonb")
    private JsonNode afterValue =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    @Column(name = "created_at")
    private Instant createdAt;

    public AccessAudit() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getActorId() {
        return actorId;
    }

    public void setActorId(Long actorId) {
        this.actorId = actorId;
    }

    public Long getTargetMemberId() {
        return targetMemberId;
    }

    public void setTargetMemberId(Long targetMemberId) {
        this.targetMemberId = targetMemberId;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public JsonNode getBeforeValue() {
        return beforeValue;
    }

    public void setBeforeValue(JsonNode beforeValue) {
        this.beforeValue = beforeValue;
    }

    public JsonNode getAfterValue() {
        return afterValue;
    }

    public void setAfterValue(JsonNode afterValue) {
        this.afterValue = afterValue;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    @PrePersist
    private void onCreate() {
        if (createdAt == null) createdAt = Instant.now().truncatedTo(MICROS);
    }
}
