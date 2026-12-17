package com.project.rampway.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;
import org.hibernate.annotations.DynamicUpdate;

import com.project.rampway.voyages.entity.VoyageStop;
import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.DynamicInsert;
import com.project.rampway.members.entity.Member;
import com.project.rampway.voyages.entity.Voyage;
import java.time.Instant;
import com.fasterxml.jackson.databind.JsonNode;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

// reservations 테이블의 영속 상태를 매핑한다.
@Entity
@org.hibernate.annotations.DynamicUpdate
@Table(name = "reservations")
@DynamicInsert
@Getter
@EntityListeners(AuditingEntityListener.class)
public class Reservation {
    // 최초 결제 승인이 완료되면 예약도 같은 트랜잭션에서 확정한다.
    public void confirmPayment(Instant approvedAt) {
        this.status = "CONFIRMED";
        this.confirmedAt = approvedAt;
    }

    // 고객이 취소하면 예약 상태와 취소 일시, 사유를 함께 기록한다.
    public void cancel(Instant cancelledAt, String reason) {
        this.status = "CANCELLED";
        this.cancelledAt = cancelledAt;
        this.cancellationReason = reason;
    }

    // 변경 요청의 결제 대기와 결과 이력을 원본 예약에 보관한다.
    // 원래 결제 행은 보존하고, 취소한 여객을 제외한 현재 예약 총액을 저장한다.
    public void reducePassengers(long total, JsonNode snapshot, JsonNode details) {
        this.totalAmount = total;
        this.fareSnapshot = snapshot;
        this.changeDetails = details;
        this.status = "PARTIALLY_CANCELLED";
    }

    public void recordChanges(JsonNode details) {
        this.changeDetails = details;
    }

    // 승인된 변경의 금액과 운임 내역만 예약에 반영한다.
    public void applyPassengerAddition(long amount, JsonNode snapshot) {
        this.totalAmount = amount;
        this.fareSnapshot = snapshot;
    }

    // 승하선 복합 키를 한 번에 이동해 새 항차의 기항 순서와 일치시킨다.
    public void movePassengerOnlyTrip(VoyageStop from, VoyageStop to, JsonNode snapshot, JsonNode details) {
        voyageId = from.getVoyageId();
        voyageIdReference = from.getVoyageIdReference();
        boardingStopId = from.getId();
        boardingStopIdReference = from;
        boardingStopOrder = from.getStopOrder();
        alightingStopId = to.getId();
        alightingStopIdReference = to;
        alightingStopOrder = to.getStopOrder();
        fareSnapshot = snapshot;
        changeDetails = details;
    }

    // JPA가 저장된 예약을 읽을 때 사용한다.
    protected Reservation() {}

    // 오는 편을 가는 편에 연결한다. 결제 주문은 대표 예약인 가는 편에만 연결한다.
    public void linkReturnLeg(Long rootId) {
        this.roundTripRootId = java.util.Objects.requireNonNull(rootId);
    }

    // 서버가 검증한 예약 정보로 결제 대기 상태의 예약을 생성한다.
    public Reservation(String reservationNumber, Long memberId, VoyageStop boarding, VoyageStop alighting,
                       String bookerName, String bookerPhone, String bookerEmail, long totalAmount,
                       Instant expiresAt, String bookingChannel, Long createdBy, JsonNode fareSnapshot) {
        if (!java.util.Objects.equals(boarding.getVoyageId(), alighting.getVoyageId())
                || boarding.getStopOrder() >= alighting.getStopOrder()) {
            throw new IllegalArgumentException("승하선 기항지는 같은 항차의 올바른 순서여야 합니다.");
        }
        this.reservationNumber = reservationNumber;
        this.memberId = memberId;
        this.bookerType = memberId == null ? "GUEST" : "MEMBER";
        this.voyageId = boarding.getVoyageId();
        this.boardingStopId = boarding.getId();
        this.boardingStopOrder = boarding.getStopOrder();
        this.alightingStopId = alighting.getId();
        this.alightingStopOrder = alighting.getStopOrder();
        this.bookerName = bookerName;
        this.bookerPhone = bookerPhone;
        this.bookerEmail = bookerEmail;
        this.totalAmount = totalAmount;
        this.expiresAt = java.util.Objects.requireNonNull(expiresAt, "대기 예약에는 만료 시각이 필요합니다.");
        this.bookingChannel = bookingChannel;
        this.createdBy = createdBy;
        this.fareSnapshot = fareSnapshot;
        this.status = "PENDING";
    }

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "boarding_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop boardingStopIdReference;

    // 복합 외래 키의 대상 행을 조회하며 범위 일치는 원본 SQL의 제약으로 보장한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alighting_stop_id", insertable = false, updatable = false,
            foreignKey = @ForeignKey(ConstraintMode.NO_CONSTRAINT))
    private VoyageStop alightingStopIdReference;

    // id 컬럼에 매핑한다.
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    // reservation_number 컬럼에 매핑한다.
    @Column(name = "reservation_number", nullable = false, unique = true, length = 50)
    private String reservationNumber;

    // member_id 컬럼에 매핑한다.
    @Column(name = "member_id")
    private Long memberId;

    // member_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "member_id", insertable = false, updatable = false)
    private Member memberIdReference;

    // booker_type 컬럼에 매핑한다.
    @Column(name = "booker_type", length = 10)
    private String bookerType;

    // voyage_id 컬럼에 매핑한다.
    @Column(name = "voyage_id", nullable = false)
    private Long voyageId;

    // voyage_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "voyage_id", insertable = false, updatable = false)
    private Voyage voyageIdReference;

    // boarding_stop_id 컬럼에 매핑한다.
    @Column(name = "boarding_stop_id", nullable = false)
    private Long boardingStopId;

    // alighting_stop_id 컬럼에 매핑한다.
    @Column(name = "alighting_stop_id", nullable = false)
    private Long alightingStopId;

    // booker_name 컬럼에 매핑한다.
    @Column(name = "booker_name", nullable = false, length = 50)
    private String bookerName;

    // booker_phone 컬럼에 매핑한다.
    @Column(name = "booker_phone", nullable = false, length = 20)
    private String bookerPhone;

    // booker_email 컬럼에 매핑한다.
    @Column(name = "booker_email", length = 255)
    private String bookerEmail;

    // total_amount 컬럼에 매핑한다.
    @Column(name = "total_amount")
    private Long totalAmount;

    // status 컬럼에 매핑한다.
    @Column(name = "status", length = 30)
    private String status;

    // expires_at 컬럼에 매핑한다.
    @Column(name = "expires_at")
    private Instant expiresAt;

    // confirmed_at 컬럼에 매핑한다.
    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    // cancelled_at 컬럼에 매핑한다.
    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    // cancellation_reason 컬럼에 매핑한다.
    @Column(name = "cancellation_reason", columnDefinition = "text")
    private String cancellationReason;

    // created_at 컬럼에 매핑한다.
    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    // updated_at 컬럼에 매핑한다.
    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    // boarding_stop_order 컬럼에 매핑한다.
    @Column(name = "boarding_stop_order", nullable = false)
    private Integer boardingStopOrder;

    // alighting_stop_order 컬럼에 매핑한다.
    @Column(name = "alighting_stop_order", nullable = false)
    private Integer alightingStopOrder;

    // booking_channel 컬럼에 매핑한다.
    @Column(name = "booking_channel", length = 10)
    private String bookingChannel;

    // created_by 컬럼에 매핑한다.
    @Column(name = "created_by")
    private Long createdBy;

    // created_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by", insertable = false, updatable = false)
    private Member createdByReference;

    // resident_verified_at 컬럼에 매핑한다.
    @Column(name = "resident_verified_at")
    private Instant residentVerifiedAt;

    // 운영자가 확인한 도서민 자격을 예약 당시의 증적으로 남긴다.
    public void recordResidentVerification(Instant verifiedAt, Long verifiedBy) {
        this.residentVerifiedAt = verifiedAt;
        this.residentVerifiedBy = verifiedBy;
    }

    // resident_verified_by 컬럼에 매핑한다.
    @Column(name = "resident_verified_by")
    private Long residentVerifiedBy;

    // resident_verified_by 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resident_verified_by", insertable = false, updatable = false)
    private Member residentVerifiedByReference;

    // round_trip_root_id 컬럼에 매핑한다.
    @Column(name = "round_trip_root_id")
    private Long roundTripRootId;

    // round_trip_root_id 외래 키의 참조 대상을 지연 조회한다.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "round_trip_root_id", insertable = false, updatable = false)
    private Reservation roundTripRootIdReference;

    // change_details 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "change_details", columnDefinition = "jsonb")
    private JsonNode changeDetails;

    // fare_snapshot 컬럼에 매핑한다.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fare_snapshot", columnDefinition = "jsonb")
    private JsonNode fareSnapshot;

    public void setId(Long id) {
        this.id = id;
    }

    public void setReservationNumber(String reservationNumber) {
        this.reservationNumber = reservationNumber;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public void setBookerType(String bookerType) {
        this.bookerType = bookerType;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public void setBoardingStopId(Long boardingStopId) {
        this.boardingStopId = boardingStopId;
    }

    public void setAlightingStopId(Long alightingStopId) {
        this.alightingStopId = alightingStopId;
    }

    public void setBookerName(String bookerName) {
        this.bookerName = bookerName;
    }

    public void setBookerPhone(String bookerPhone) {
        this.bookerPhone = bookerPhone;
    }

    public void setBookerEmail(String bookerEmail) {
        this.bookerEmail = bookerEmail;
    }

    public void setTotalAmount(Long totalAmount) {
        this.totalAmount = totalAmount;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public void setCancellationReason(String cancellationReason) {
        this.cancellationReason = cancellationReason;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public void setBoardingStopOrder(Integer boardingStopOrder) {
        this.boardingStopOrder = boardingStopOrder;
    }

    public void setAlightingStopOrder(Integer alightingStopOrder) {
        this.alightingStopOrder = alightingStopOrder;
    }

    public void setBookingChannel(String bookingChannel) {
        this.bookingChannel = bookingChannel;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public void setChangeDetails(JsonNode changeDetails) {
        this.changeDetails = changeDetails;
    }

    public void setFareSnapshot(JsonNode fareSnapshot) {
        this.fareSnapshot = fareSnapshot;
    }

    // 재요청 비교에 사용할 기존 현장 접수 원본이다.
    public JsonNode getOnsiteRequest() {
        return changeDetails == null ? null : changeDetails.get("onsiteRequest");
    }

    public void setOnsiteRequest(JsonNode request) {
        var details =
                changeDetails != null && changeDetails.isObject()
                        ? ((com.fasterxml.jackson.databind.node.ObjectNode) changeDetails)
                                .deepCopy()
                        : new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        details.set("onsiteRequest", request);
        changeDetails = details;
    }

    // 현장 등록의 초기 상태는 기존 관리자 생성 계약을 따른다.
    public static Reservation createForAdmin() {
        var reservation = new Reservation();
        reservation.bookerType = "MEMBER";
        reservation.totalAmount = 0L;
        reservation.status = "PENDING";
        reservation.bookingChannel = "ONLINE";
        return reservation;
    }
}
