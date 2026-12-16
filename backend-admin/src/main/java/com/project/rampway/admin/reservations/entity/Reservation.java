package com.project.rampway.admin.reservations.entity;

import static java.time.temporal.ChronoUnit.MICROS;

import com.fasterxml.jackson.databind.JsonNode;

import jakarta.persistence.*;

import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

// 예약자·승하선 구간·금액·상태를 보존하고 온라인·현장 예약을 booking_channel로 구분한다.
@Entity
@Table(name = "reservations")
@DynamicInsert
@DynamicUpdate
public class Reservation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "reservation_number", length = 50)
    private String reservationNumber;

    @Column(name = "member_id")
    private Long memberId;

    @Column(name = "booker_type", length = 10)
    private String bookerType = "MEMBER";

    @Column(name = "voyage_id")
    private Long voyageId;

    @Column(name = "boarding_stop_id")
    private Long boardingStopId;

    @Column(name = "alighting_stop_id")
    private Long alightingStopId;

    @Column(name = "booker_name", length = 50)
    private String bookerName;

    @Column(name = "booker_phone", length = 20)
    private String bookerPhone;

    @Column(name = "booker_email", length = 255)
    private String bookerEmail;

    @Column(name = "total_amount")
    private Long totalAmount = 0L;

    @Column(name = "status", length = 30)
    private String status = "PENDING";

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(name = "cancellation_reason")
    private String cancellationReason;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "boarding_stop_order")
    private Integer boardingStopOrder;

    @Column(name = "alighting_stop_order")
    private Integer alightingStopOrder;

    @Column(name = "booking_channel", length = 10)
    private String bookingChannel = "ONLINE";

    @Column(name = "created_by")
    private Long createdBy;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "change_details", columnDefinition = "jsonb")
    private JsonNode changeDetails =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fare_snapshot", columnDefinition = "jsonb")
    private JsonNode fareSnapshot =
            new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();

    public Reservation() {}

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getReservationNumber() {
        return reservationNumber;
    }

    public void setReservationNumber(String reservationNumber) {
        this.reservationNumber = reservationNumber;
    }

    public Long getMemberId() {
        return memberId;
    }

    public void setMemberId(Long memberId) {
        this.memberId = memberId;
    }

    public String getBookerType() {
        return bookerType;
    }

    public void setBookerType(String bookerType) {
        this.bookerType = bookerType;
    }

    public Long getVoyageId() {
        return voyageId;
    }

    public void setVoyageId(Long voyageId) {
        this.voyageId = voyageId;
    }

    public Long getBoardingStopId() {
        return boardingStopId;
    }

    public void setBoardingStopId(Long boardingStopId) {
        this.boardingStopId = boardingStopId;
    }

    public Long getAlightingStopId() {
        return alightingStopId;
    }

    public void setAlightingStopId(Long alightingStopId) {
        this.alightingStopId = alightingStopId;
    }

    public String getBookerName() {
        return bookerName;
    }

    public void setBookerName(String bookerName) {
        this.bookerName = bookerName;
    }

    public String getBookerPhone() {
        return bookerPhone;
    }

    public void setBookerPhone(String bookerPhone) {
        this.bookerPhone = bookerPhone;
    }

    public String getBookerEmail() {
        return bookerEmail;
    }

    public void setBookerEmail(String bookerEmail) {
        this.bookerEmail = bookerEmail;
    }

    public Long getTotalAmount() {
        return totalAmount;
    }

    public void setTotalAmount(Long totalAmount) {
        this.totalAmount = totalAmount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public void setExpiresAt(Instant expiresAt) {
        this.expiresAt = expiresAt;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }

    public void setConfirmedAt(Instant confirmedAt) {
        this.confirmedAt = confirmedAt;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setCancelledAt(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
    }

    public String getCancellationReason() {
        return cancellationReason;
    }

    public void setCancellationReason(String cancellationReason) {
        this.cancellationReason = cancellationReason;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    public Integer getBoardingStopOrder() {
        return boardingStopOrder;
    }

    public void setBoardingStopOrder(Integer boardingStopOrder) {
        this.boardingStopOrder = boardingStopOrder;
    }

    public Integer getAlightingStopOrder() {
        return alightingStopOrder;
    }

    public void setAlightingStopOrder(Integer alightingStopOrder) {
        this.alightingStopOrder = alightingStopOrder;
    }

    public String getBookingChannel() {
        return bookingChannel;
    }

    public void setBookingChannel(String bookingChannel) {
        this.bookingChannel = bookingChannel;
    }

    public Long getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(Long createdBy) {
        this.createdBy = createdBy;
    }

    public JsonNode getChangeDetails() {
        return changeDetails;
    }

    public void setChangeDetails(JsonNode changeDetails) {
        this.changeDetails = changeDetails;
    }

    public JsonNode getFareSnapshot() {
        return fareSnapshot;
    }

    public void setFareSnapshot(JsonNode fareSnapshot) {
        this.fareSnapshot = fareSnapshot;
    }

    // 중복 현장 예약 확인에 필요한 원 요청을 change_details에서 읽으며 별도 DB 컬럼으로 취급하지 않는다.
    @Transient
    public JsonNode getOnsiteRequest() {
        return changeDetails == null ? null : changeDetails.get("onsiteRequest");
    }

    // 다른 예약 변경 정보는 유지한 채 현장 접수 원본만 기존 JSON에 추가한다.
    public void setOnsiteRequest(JsonNode request) {
        var details =
                changeDetails != null && changeDetails.isObject()
                        ? ((com.fasterxml.jackson.databind.node.ObjectNode) changeDetails)
                                .deepCopy()
                        : new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
        details.set("onsiteRequest", request);
        changeDetails = details;
    }

    @PrePersist
    private void onCreate() {
        if (createdAt == null) createdAt = Instant.now().truncatedTo(MICROS);
    }

    @PreUpdate
    private void onUpdate() {
        updatedAt = Instant.now().truncatedTo(MICROS);
    }
}
