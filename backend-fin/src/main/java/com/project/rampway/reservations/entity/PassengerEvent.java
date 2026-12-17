package com.project.rampway.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import java.time.Instant;

// passenger_events 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "passenger_events")
@DynamicInsert
@Getter
@Setter
public class PassengerEvent {
    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "passenger_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Passenger passengerIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reservation_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private Reservation reservationIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop voyageStopIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // passenger_id 컬럼에 매핑한다.
    @Column(name = "passenger_id", nullable = false)
    private Long passengerId;

    // reservation_id 컬럼에 매핑한다.
    @Column(name = "reservation_id", nullable = false)
    private Long reservationId;

    // voyage_stop_id 컬럼에 매핑한다.
    @Column(name = "voyage_stop_id", nullable = false)
    private Long voyageStopId;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // actor_id 컬럼에 매핑한다.
    @Column(name = "actor_id", nullable = false)
    private Long actorId;

    // actor_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "actor_id", insertable = false, updatable = false)
    private Member actorIdReference;

    // event_type 컬럼에 매핑한다.
    @Column(name = "event_type", nullable = false, length = 20)
    private String eventType;

    // occurred_at 컬럼에 매핑한다.
    @Column(name = "occurred_at")
    private Instant occurredAt;

    // 관리자 생성 요청에 기존 초기값을 적용한다.
    public static PassengerEvent createForAdmin() {
        var entity = new PassengerEvent();
        return entity;
    }

    @PrePersist
    private void onCreate() {
        if (occurredAt == null) occurredAt = Instant.now().truncatedTo(MICROS);
    }
}
