package com.project.rampway.members.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// access_audits 테이블의 영속 상태를 매핑한다.
@Entity
@Table(name = "access_audits")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class AccessAudit {
    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // actor_id 컬럼에 매핑한다.
    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    // actor_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", insertable = false, updatable = false)
    private Member actorIdReference;

    // target_member_id 컬럼에 매핑한다.
    @Column(name = "target_member_id", nullable = false)
    private Long targetMemberId;

    // target_member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "target_member_id", insertable = false, updatable = false)
    private Member targetMemberIdReference;

    // action 컬럼에 매핑한다.
    @Column(name = "action", nullable = false, length = 30)
    private String action;

    // before_value 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "before_value", columnDefinition = "jsonb")
    private JsonNode beforeValue;

    // after_value 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "after_value", columnDefinition = "jsonb")
    private JsonNode afterValue;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;
}
