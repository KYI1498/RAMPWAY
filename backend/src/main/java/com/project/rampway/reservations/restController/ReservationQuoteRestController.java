package com.project.rampway.reservations.restController;

import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.ReservationQuoteService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 로그인 전에도 고객이 선택한 편도·왕복 운임을 확인할 수 있다.
@RestController
@RequestMapping("/api/reservations")
public class ReservationQuoteRestController {
    private final ReservationQuoteService quoteService;

    public ReservationQuoteRestController(ReservationQuoteService quoteService) {
        this.quoteService = quoteService;
    }

    // 견적은 운임만 반환하며 예약 대기나 결제 주문을 생성하지 않는다.
    @PostMapping("/quote")
    public ReservationDtos.Quote quote(@Valid @RequestBody ReservationDtos.QuoteRequest request) {
        return quoteService.quote(request);
    }
}
