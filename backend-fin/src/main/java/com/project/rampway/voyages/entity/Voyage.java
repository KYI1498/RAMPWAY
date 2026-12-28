package com.project.rampway.voyages.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.vessels.entity.Vessel;
import java.time.Instant;
import java.time.LocalDate;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// voyages 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "voyages")
@DynamicInsert
@Getter
@Setter
@EntityListeners(AuditingEntityListener.class)
public class Voyage {
    public boolean isAdminTestVoyage() {
        return voyageNumber != null && voyageNumber.startsWith("TEST-V74-DAILY-");
    }

    // 시연 운항은 관리자에게만 노출하고 고객 검색·예약에서는 제외한다.
    public boolean isCustomerHidden() {
        return isAdminTestVoyage() || "STERN_40_DEMO".equals(statusReason)
                || "에스트래픽호-20261230-0750".equals(voyageNumber);
    }

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // vessel_id 컬럼에 매핑한다.
    @Column(name = "vessel_id", nullable = false)
    private Long vesselId;

    // vessel_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vessel_id", insertable = false, updatable = false)
    private Vessel vesselIdReference;

    // voyage_number 컬럼에 매핑한다.
    @Column(name = "voyage_number", nullable = false, unique = true, length = 50)
    private String voyageNumber;

    // operation_date 컬럼에 매핑한다.
    @Column(name = "operation_date", nullable = false)
    private LocalDate operationDate;

    // scheduled_departure_at 컬럼에 매핑한다.
    @Column(name = "scheduled_departure_at", nullable = false)
    private Instant scheduledDepartureAt;

    // 항차에 확정된 온라인 예약 마감을 보관한다.
    @Column(name = "online_booking_closes_at")
    private Instant onlineBookingClosesAt;

    // 명시된 마감을 유지하고 미설정 항차는 출항 전날 한국 시간 23:59에 마감한다.
    public Instant onlineBookingDeadline() {
        if (onlineBookingClosesAt != null) return onlineBookingClosesAt;
        return defaultOnlineBookingDeadline(scheduledDepartureAt);
    }

    public static Instant defaultOnlineBookingDeadline(Instant departure) {
        if (departure == null) return null;
        var zone = java.time.ZoneId.of("Asia/Seoul");
        return departure.atZone(zone).toLocalDate().minusDays(1)
                .atTime(23, 59).atZone(zone).toInstant();
    }

    // scheduled_arrival_at 컬럼에 매핑한다.
    @Column(name = "scheduled_arrival_at", nullable = false)
    private Instant scheduledArrivalAt;

    // actual_departure_at 컬럼에 매핑한다.
    @Column(name = "actual_departure_at")
    private Instant actualDepartureAt;

    // actual_arrival_at 컬럼에 매핑한다.
    @Column(name = "actual_arrival_at")
    private Instant actualArrivalAt;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 30)
    private String status;

    // status_reason 컬럼에 매핑한다.
    @Column(name = "status_reason", columnDefinition = "text")
    private String statusReason;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // 관리자 기능에서도 사용하는 공용 컬럼이다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "vehicle_space_policy_snapshot", columnDefinition = "jsonb")
    private JsonNode vehicleSpacePolicySnapshot;

    public void setVehicleSpacePolicySnapshot(JsonNode vehicleSpacePolicySnapshot) {
        this.vehicleSpacePolicySnapshot = vehicleSpacePolicySnapshot;
    }

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static Voyage createForAdmin() {
        var entity = new Voyage();
        entity.status = "SCHEDULED";
        return entity;
    }
}
