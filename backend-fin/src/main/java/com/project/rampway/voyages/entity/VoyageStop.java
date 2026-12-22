package com.project.rampway.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.ports.entity.Port;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// voyage_stops 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "voyage_stops")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class VoyageStop {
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

    // port_id 컬럼에 매핑한다.
    @Column(name = "port_id", nullable = false)
    private Long portId;

    // port_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "port_id", insertable = false, updatable = false)
    private Port portIdReference;

    // stop_order 컬럼에 매핑한다.
    @Column(name = "stop_order", nullable = false)
    private Integer stopOrder;

    // scheduled_arrival_at 컬럼에 매핑한다.
    @Column(name = "scheduled_arrival_at")
    private Instant scheduledArrivalAt;

    // scheduled_departure_at 컬럼에 매핑한다.
    @Column(name = "scheduled_departure_at")
    private Instant scheduledDepartureAt;

    // actual_arrival_at 컬럼에 매핑한다.
    @Column(name = "actual_arrival_at")
    private Instant actualArrivalAt;

    // actual_departure_at 컬럼에 매핑한다.
    @Column(name = "actual_departure_at")
    private Instant actualDepartureAt;

    // boarding_allowed 컬럼에 매핑한다.
    @Column(name = "boarding_allowed")
    private Boolean boardingAllowed;

    // alighting_allowed 컬럼에 매핑한다.
    @Column(name = "alighting_allowed")
    private Boolean alightingAllowed;

    // reservation_deadline_at 컬럼에 매핑한다.
    @Column(name = "reservation_deadline_at")
    private Instant reservationDeadlineAt;

    // boarding_deadline_at 컬럼에 매핑한다.
    @Column(name = "boarding_deadline_at")
    private Instant boardingDeadlineAt;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 20)
    private String status;

    @Column(name = "ramp_state", nullable = false, length = 10)
    private String rampState = "CLOSED";

    @Column(name = "ramp_closed_at")
    private Instant rampClosedAt;

    @Column(name = "ramp_closed_by")
    private Long rampClosedBy;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // deadline_overrides 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "deadline_overrides", columnDefinition = "jsonb")
    private JsonNode deadlineOverrides;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static VoyageStop createForAdmin() {
        var entity = new VoyageStop();
        entity.boardingAllowed = true;
        entity.alightingAllowed = true;
        entity.status = "SCHEDULED";
        entity.deadlineOverrides = new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        return entity;
    }
}
