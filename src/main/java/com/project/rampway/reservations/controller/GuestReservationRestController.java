package com.project.rampway.reservations.controller;

import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.ReservationQueryService;
import com.project.rampway.security.SessionPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 이메일로 예약 관리를 인증한 비회원의 예약 조회를 받는다.
@RestController
@RequestMapping("/api/guest/reservations")
public class GuestReservationRestController {
    private final ReservationQueryService queryService;

    // 예약 조회와 권한 검사는 조회 서비스에 위임한다.
    public GuestReservationRestController(ReservationQueryService queryService) {
        this.queryService = queryService;
    }

    public record Lookup(
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max = 50) String reservationNumber,
            @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Email
            @jakarta.validation.constraints.Size(max = 255) String email) {}

    @org.springframework.web.bind.annotation.PostMapping("/lookup")
    public ResponseEntity<ReservationDtos.GuestLookup> lookup(
            @jakarta.validation.Valid @org.springframework.web.bind.annotation.RequestBody Lookup request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(queryService.lookupGuest(request.reservationNumber().strip(), request.email().strip()));
    }

    // 인증 세션에 연결된 한 건을 반환하고 상세 응답은 캐시에 남기지 않는다.
    @GetMapping("/me")
    public ResponseEntity<ReservationDtos.Detail> detail(@AuthenticationPrincipal SessionPrincipal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.guestDetail(actor));
    }
}
