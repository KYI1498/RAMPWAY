package com.project.rampway.siteadmin.controller;

import com.project.rampway.siteadmin.service.RoundTripOrders;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 관리자에게 왕복 예약의 연결과 주문번호 기반 통합 조회를 제공합니다. */
@RestController
@RequestMapping("/api/admin/round-trip-orders")
public class RoundTripOrderController {
    private final RoundTripOrders orders;

    RoundTripOrderController(RoundTripOrders orders) {
        this.orders = orders;
    }

    /** ADMIN과 SUPER_ADMIN이 기존 예약·결제·환불을 함께 확인합니다. */
    @GetMapping("/{orderNumber}")
    public ResponseEntity<RoundTripOrders.Order> get(
            @PathVariable @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String orderNumber) {
        return SiteAdminController.noStore(orders.get(orderNumber));
    }

    /** SUPER_ADMIN이 가는 편과 오는 편을 연결합니다. */
    @PutMapping("/{orderNumber}")
    public ResponseEntity<RoundTripOrders.Order> link(
            @PathVariable @Pattern(regexp = "[A-Za-z0-9._-]{1,100}") String orderNumber,
            @Valid @RequestBody LinkInput input) {
        return SiteAdminController.noStore(orders.link(orderNumber, input.outboundReservationId(), input.returnReservationId()));
    }

    public record LinkInput(@NotNull @Positive Long outboundReservationId, @NotNull @Positive Long returnReservationId) {}
}
