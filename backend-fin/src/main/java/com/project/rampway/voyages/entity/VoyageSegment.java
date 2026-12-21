package com.project.rampway.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import java.time.Instant;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// voyage_segments 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "voyage_segments")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class VoyageSegment {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "departure_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop departureStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "arrival_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop arrivalStopIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // voyage_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_id", insertable = false, updatable = false)
    private Voyage voyageIdReference;

    // departure_stop_id 컬럼에 매핑한다.
    @Column(name = "departure_stop_id", nullable = false)
    private Long departureStopId;

    // arrival_stop_id 컬럼에 매핑한다.
    @Column(name = "arrival_stop_id", nullable = false)
    private Long arrivalStopId;

    // segment_order 컬럼에 매핑한다.
    @Column(name = "segment_order", nullable = false)
    private Integer segmentOrder;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    // 해당 구간의 현장 화이트리스트 확보 면적을 배치 입력 확정 후 일반 풀에 개방한 시각.
    @Column(name = "whitelist_released_at")
    private Instant whitelistReleasedAt;

    // DB 보호 트리거가 요구하는 관리자·사유 감사 기록을 기존 이벤트 배열에 추가한다.
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "protection_release_details", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode protectionReleaseDetails;

    public void recordWhitelistRelease(Instant releasedAt, long releasedBy, String reason) {
        if (whitelistReleasedAt != null) return;
        if (releasedAt == null || releasedBy <= 0 || reason == null || reason.isBlank())
            throw new IllegalArgumentException("Whitelist release needs an actor, reason and timestamp.");
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var details = protectionReleaseDetails == null
                ? mapper.createArrayNode()
                : protectionReleaseDetails.isArray()
                        ? (com.fasterxml.jackson.databind.node.ArrayNode) protectionReleaseDetails.deepCopy()
                        : null;
        if (details == null)
            throw new IllegalStateException("Protection release details must be a JSON array.");
        var event = details.addObject();
        event.put("pool", "WHITELIST");
        event.put("releasedAt", releasedAt.toString());
        event.put("releasedBy", releasedBy);
        event.put("reason", reason.strip());
        protectionReleaseDetails = details;
        whitelistReleasedAt = releasedAt;
    }

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // arrival_order 컬럼은 DB에서 계산한다.
    @org.hibernate.annotations.Generated(event = {org.hibernate.generator.EventType.INSERT, org.hibernate.generator.EventType.UPDATE})
    @Column(name = "arrival_order", insertable = false, updatable = false)
    private Integer arrivalOrder;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VoyageSegment createForAdmin() {
        var entity = new VoyageSegment();
        entity.status = "OPEN";
        return entity;
    }
}
