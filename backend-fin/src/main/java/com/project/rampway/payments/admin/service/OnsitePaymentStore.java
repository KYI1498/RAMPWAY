package com.project.rampway.payments.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.payments.admin.dto.OnsitePayment.Receipt;
import com.project.rampway.payments.entity.Payment;
import com.project.rampway.payments.repository.*;
import com.project.rampway.reservations.repository.ReservationRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

// 현장 예약·결제 행을 잠가 결제 키를 확보하고 승인·실패 결과를 DB에 반영한다.
@Service
public class OnsitePaymentStore {
    private final ReservationRepository reservations;
    private final PaymentRepository payments;
    private final JpaJson json;

    public OnsitePaymentStore(
            ReservationRepository reservations, PaymentRepository payments, JpaJson json) {
        this.reservations = reservations;
        this.payments = payments;
        this.json = json;
    }

    // ONSITE 예약만 잠가 읽는다.
    // 사용자 온라인 예약은 현장 결제 대상으로 선택하지 않는다.
    public JsonNode lockReservation(long id) {
        var r =
                reservations
                        .findByIdForUpdate(id)
                        .filter(b -> "ONSITE".equals(b.getBookingChannel()))
                        .orElseThrow(
                                () ->
                                        new AdminRequestException(
                                                HttpStatus.NOT_FOUND,
                                                "ONSITE_RESERVATION_NOT_FOUND",
                                                "현장 예약을 찾을 수 없습니다."));
        return json.view(r);
    }

    // 예약의 PENDING·PAID 결제를 조회하고 변경 단계에서는 행을 잠근다.
    public JsonNode payment(long reservation, boolean lock) {
        return payments.findByReservationIdOrderById(reservation).stream()
                .filter(p -> List.of("PENDING", "PAID").contains(p.getStatus()))
                .findFirst()
                .map(p -> json.view(lock ? payments.findByIdForUpdate(p.getId()).orElseThrow() : p))
                .orElse(null);
    }

    // 서버 계산 금액과 현장 주문번호로 PENDING 결제를 생성한다.
    public void create(long reservation, long amount) {
        var p = Payment.createForAdmin();
        p.setReservationId(reservation);
        p.setOrderNumber("ONS-P-" + UUID.randomUUID());
        p.setAmount(amount);
        p.setStatus("PENDING");
        payments.saveAndFlush(p);
    }

    // 결제사 호출 전 결제 키를 확보하여 다른 결제 키의 중복 승인을 차단한다.
    public void claim(long id, String key) {
        var p = payments.findByIdForUpdate(id).orElseThrow();
        p.setPaymentKey(key);
        payments.saveAndFlush(p);
    }

    // 검증된 결제를 PAID로, 연결 예약을 CONFIRMED로 함께 변경한다.
    public void complete(
            long id, long reservation, String key, String method, OffsetDateTime paidAt) {
        var p = payments.findByIdForUpdate(id).orElseThrow();
        p.setStatus("PAID");
        p.setPaymentKey(key);
        p.setPaymentMethod(method);
        p.setPaidAt(paidAt.toInstant());
        payments.save(p);
        var r = reservations.findByIdForUpdate(reservation).orElseThrow();
        r.setStatus("CONFIRMED");
        r.setConfirmedAt(Instant.now().truncatedTo(MICROS));
        reservations.saveAndFlush(r);
    }

    // 승인이 거절된 PENDING 결제만 FAILED로 변경한다.
    public void fail(long id) {
        var p = payments.findByIdForUpdate(id).orElseThrow();
        if ("PENDING".equals(p.getStatus())) {
            p.setStatus("FAILED");
            payments.save(p);
        }
    }

    // 현장 결제 화면에 필요한 ID·주문번호·금액·상태를 반환한다.
    public Receipt receipt(JsonNode p) {
        return new Receipt(
                p.path("id").asLong(),
                p.path("orderNumber").asString(),
                p.path("amount").asLong(),
                p.path("status").asString(),
                p.path("reservationId").asLong());
    }
}
