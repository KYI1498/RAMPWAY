package com.project.rampway.members.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.voyages.entity.VoyageStop;
import java.time.Instant;

// stop_assignments 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "stop_assignments")
@DynamicInsert
@org.hibernate.annotations.DynamicUpdate
@Getter
@Setter
public class StopAssignment {
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // member_id 컬럼에 매핑한다.
    @Column(name = "member_id", nullable = false)
    private Long memberId;

    // member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", insertable = false, updatable = false)
    private Member memberIdReference;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // voyage_stop_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false)
    private VoyageStop voyageStopIdReference;

    // assigned_by 컬럼에 매핑한다.
    @Column(name = "assigned_by", nullable = false)
    private Long assignedBy;

    // assigned_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "assigned_by", insertable = false, updatable = false)
    private Member assignedByReference;

    // assigned_at 컬럼에 매핑한다.
    @Column(name = "assigned_at")
    private Instant assignedAt;

    // ended_at 컬럼에 매핑한다.
    @Column(name = "ended_at")
    private Instant endedAt;

    // active_role 컬럼은 DB에서 계산한다.
    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT, org.hibernate.generator.EventType.UPDATE})
    @Column(name = "active_role", insertable = false, updatable = false, length = 20)
    private String activeRole;
    // 관리자 등록과 고객 권한 조회에서 동일한 배정 행을 사용한다.
    @PrePersist
    private void initializeAssignedAt() {
        if (assignedAt == null) assignedAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    }
}
