package com.project.rampway.admin.members.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

import java.time.Instant;

// 현장 관리자에게 배정한 운항 기항지와 배정·종료 시각을 저장한다.
@Entity
@Table(name = "stop_assignments")
@DynamicInsert
@DynamicUpdate
public class StopAssignment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "voyage_stop_id")
    private Long voyageStopId;

    @Column(name = "assigned_by")
    private Long assignedBy;

    @Column(name = "assigned_at")
    private Instant assignedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "active_role", length = 20, insertable = false, updatable = false)
    private String activeRole;

    public StopAssignment() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public Long getVoyageStopId() {
        return voyageStopId;
    }

    public void setVoyageStopId(Long voyageStopId) {
        this.voyageStopId = voyageStopId;
    }

    public Long getAssignedBy() {
        return assignedBy;
    }

    public void setAssignedBy(Long assignedBy) {
        this.assignedBy = assignedBy;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }

    public void setAssignedAt(Instant assignedAt) {
        this.assignedAt = assignedAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public void setEndedAt(Instant endedAt) {
        this.endedAt = endedAt;
    }

    public String getActiveRole() {
        return activeRole;
    }

    @PrePersist
    private void onCreate() {
        if (assignedAt == null) assignedAt = Instant.now().truncatedTo(MICROS);
    }
}
