package com.project.rampway.reservations.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.reservations.admin.dto.OnsiteBooking.Booking;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Quote;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Reservation;
import com.project.rampway.reservations.admin.service.OnsiteReservationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/onsite-reservations")
public class OnsiteReservationController {
    private final OnsiteReservationService reservations;

    public OnsiteReservationController(OnsiteReservationService reservations) {
        this.reservations = reservations;
    }

    // 담당 기항지·구간별 정원·중량·운임과 가상 배치 가능 여부를 확인한다.
    // 이 단계에서는 예약을 저장하지 않는다.
    @PostMapping("/availability")
    public ResponseEntity<Quote> availability(@Valid @RequestBody Booking input, Principal actor) {
        return noStore(reservations.availability(Long.parseLong(actor.getName()), input));
    }

    // 관리자와 요청 키로 중복 접수를 구분한다.
    // AI 확인 후 운항·갑판을 잠그고 입력·운임을 재검사하여 ONSITE 예약을 저장한다.
    @PostMapping
    public ResponseEntity<Reservation> create(
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            @Valid @RequestBody Booking input,
            Principal actor) {
        return ResponseEntity.status(201)
                .body(reservations.create(Long.parseLong(actor.getName()), key, input));
    }
}
