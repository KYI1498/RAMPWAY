package com.project.rampway.payments.admin.service;


import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.payments.admin.dto.OnsitePayment.Receipt;
import com.project.rampway.payments.repository.*;
import com.project.rampway.reservations.repository.ReservationRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;

import java.util.List;

// 관리자 결제의 범위 확인·기존 주문 조회만 담당한다. 생성·승인·상태 전이는 공통 결제 서비스에서 수행한다.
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
        // 엔티티 전체를 직렬화하면 지연 로딩 관계/프록시가 노출되므로 필요한 값만 변환한다.
        var view = new java.util.LinkedHashMap<String,Object>();
        view.put("id",r.getId()); view.put("boardingStopId",r.getBoardingStopId());
        view.put("status",r.getStatus()); view.put("totalAmount",r.getTotalAmount()); view.put("expiresAt",r.getExpiresAt());
        return json.view(view);
    }

    // 최초 결제의 진행/정산 이력을 조회한다. 차액 결제를 최초 주문으로 잘못 재사용하지 않는다.
    public JsonNode payment(long reservation, boolean lock) {
        return payments.findByReservationIdOrderById(reservation).stream()
                .filter(p -> "INITIAL".equals(p.getPurpose()) && List.of("PENDING", "PAID", "PARTIALLY_REFUNDED", "REFUNDED").contains(p.getStatus()))
                .findFirst()
                .map(p -> {
                    var row=lock ? payments.findByIdForUpdate(p.getId()).orElseThrow() : p;
                    var view=new java.util.LinkedHashMap<String,Object>();
                    view.put("id",row.getId()); view.put("reservationId",row.getReservationId());
                    view.put("orderNumber",row.getOrderNumber()); view.put("amount",row.getAmount());
                    view.put("status",row.getStatus()); view.put("paymentKey",row.getPaymentKey());
                    return json.view(view);
                })
                .orElse(null);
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
