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

// 관리자 공통 접수 API와 기존 현장 API를 같은 서비스로 처리한다.
// 경로는 두 개지만 예약·결제를 두 번 만들지 않으며 동일 요청 키는 같은 관리자 기준으로 재사용한다.
// 서비스에서 담당 범위를 확인하고 기존 ONSITE 채널로 저장한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping({"/api/admin/onsite-reservations", "/api/admin/vehicle-reservations"})
public class OnsiteReservationController {
    private final OnsiteReservationService reservations;

    public OnsiteReservationController(OnsiteReservationService reservations) {
        this.reservations = reservations;
    }

    // 담당 기항지·구간별 정원·중량·운임과 가상 배치 가능 여부를 확인한다.
    // 이 단계에서는 예약을 저장하지 않는다.
    // 프런트 연동: 고정 대수 상한 없이 선박 잔여 용량 기준의 전체 명단으로 조회한 totalAmount를 생성 요청 expectedTotalAmount에 넣는다.
    // 조회 성공만으로 자리를 확보하지 않으며 생성 시 용량·운임·배치 입력을 다시 검증한다.
    @PostMapping("/availability")
    public ResponseEntity<Quote> availability(@Valid @RequestBody Booking input, Principal actor) {
        return noStore(reservations.availability(Long.parseLong(actor.getName()), input));
    }

    // 관리자와 요청 키로 중복 접수를 구분한다.
    // AI 확인 후 운항·갑판을 잠그고 입력·운임을 재검사하여 ONSITE 예약을 저장한다.
    /**
     * 모든 관리자 역할이 접수할 수 있으며 서비스에서 현재 담당 범위를 확인한다. 같은 요청의 통신 재시도에는 같은 Idempotency-Key와 본문을 사용한다.
     * 본문을 바꾸어 새 접수를 시작할 때는 새 키를 사용한다. 같은 키에 다른 본문은 충돌로 거절한다.
     * 유료 예약은 PENDING으로 생성되고 현장 결제 API로 확정한다. 총액 0원 예약은 바로 CONFIRMED다.
     */
    @PostMapping
    public ResponseEntity<Reservation> create(
            @RequestHeader("Idempotency-Key") @Pattern(regexp = "[!-~]{1,100}") String key,
            @Valid @RequestBody Booking input,
            Principal actor) {
        return ResponseEntity.status(201)
                .body(reservations.create(Long.parseLong(actor.getName()), key, input));
    }
}
