package com.project.rampway.reservations.restController;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.AdminReservationQueries;
import com.project.rampway.reservations.service.FieldReservationQueries;
import com.project.rampway.reservations.service.ReservationCancellationService;
import com.project.rampway.security.AdminSessionPrincipal;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.service.VehicleService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.time.LocalDate;
import java.util.Map;

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin")
public class AdminReservationController {
    private final AdminReservationQueries reservations;
    private final VehicleService vehicles;
    private final FieldReservationQueries fieldReservations;
    private final ReservationCancellationService cancellations;

    public AdminReservationController(AdminReservationQueries reservations,
            VehicleService vehicles,
            FieldReservationQueries fieldReservations,
            ReservationCancellationService cancellations) {
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.fieldReservations = fieldReservations;
        this.cancellations = cancellations;
    }

    // 관리자가 회원·예약자 구분·상태·생성일로 운영 예약을 조회한다.
    @GetMapping("/reservations")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<AdminPage<Map<String, Object>>> reservations(
            Authentication authentication,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(required = false) String bookerType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate createdDate,
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        SessionPrincipal actor = AdminSessionPrincipal.from(authentication);
        // 기존 화면의 공통 경로도 현장 관리자에게는 담당 기항지만 반환한다.
        if (actor != null && actor.role() == Role.FIELD_MANAGER) {
            return noStore(fieldReservations.list(actor, keyword, bookerType, status, createdDate, memberId, page, size));
        }
        if (actor == null || actor.role() != Role.SUPER_ADMIN) throw ApiException.forbidden();
        return noStore(
                reservations.reservations(
                        keyword, bookerType, status, createdDate, memberId, page, size));
    }

    // 관리자가 예약과 연결 승객·차량·결제 정보를 함께 조회한다.
    @GetMapping("/reservations/{id}")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<Map<String, Object>> reservation(
            Authentication authentication,
            @PathVariable @Positive long id) {
        SessionPrincipal actor = AdminSessionPrincipal.from(authentication);
        if (actor != null && actor.role() == Role.FIELD_MANAGER) {
            return noStore(fieldReservations.detail(actor, id));
        }
        if (actor == null || actor.role() != Role.SUPER_ADMIN) throw ApiException.forbidden();
        return noStore(reservations.reservation(id));
    }

    // 현장 예약 취소는 관리자 필터 인증을 SessionPrincipal로 변환해 취소 서비스의 쓰기 트랜잭션을 시작한다.
    @PostMapping("/reservations/{id}/cancel")
    public ReservationDtos.Detail cancel(
            Authentication authentication,
            @PathVariable Long id,
            @Valid @RequestBody(required = false) ReservationDtos.Cancel request) {
        SessionPrincipal actor = AdminSessionPrincipal.from(authentication);
        if (actor == null) throw ApiException.forbidden();
        return cancellations.cancelOnsite(actor, id, request);
    }

    // 기존 경로와 관리자 공통 경로는 같은 JSON 계약과 범위 검사를 사용한다.
    // 현장·선박 관리자는 query의 boardingStopId가 필수다. 일반·최고관리자는 생략 가능하다.
    // 본문의 plateNumber로 조회하며 예약 저장·금액 계산·자리 확보는 하지 않는다.
    @PostMapping({"/reservations/vehicle-lookup", "/vehicle-reservations/vehicle-lookup"})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ResponseEntity<VehicleDtos.AdminBookingVehicle> vehicleLookup(
            Principal actor,
            @Valid @RequestBody VehicleDtos.Lookup input,
            @RequestParam(required = false) @Positive Long boardingStopId) {
        return noStore(vehicles.lookupForAdminBooking(Long.parseLong(actor.getName()), input, boardingStopId));
    }
}
