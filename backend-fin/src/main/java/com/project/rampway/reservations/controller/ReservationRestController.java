package com.project.rampway.reservations.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.payments.dto.PaymentDtos;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.ReservationCreationService;
import com.project.rampway.reservations.service.ReservationCancellationService;
import com.project.rampway.reservations.service.ReservationPaymentService;
import com.project.rampway.reservations.service.ReservationQueryService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 인증된 고객의 예약 생성과 조회 요청을 받는다.
@RestController
@RequestMapping("/api/reservations")
public class ReservationRestController {
    private final ReservationCreationService creationService;
    private final ReservationQueryService queryService;
    private final ReservationCancellationService cancellationService;
    private final ReservationPaymentService paymentService;
    private final com.project.rampway.reservations.service.ReservationScheduleChangeService schedules;

    // 예약 생성, 조회, 취소, 결제 요청은 각각 해당 서비스에 위임한다.
    public ReservationRestController(ReservationCreationService creationService, ReservationQueryService queryService,
                                     ReservationCancellationService cancellationService,
                                     ReservationPaymentService paymentService,
                                     com.project.rampway.reservations.service.ReservationScheduleChangeService schedules) {
        this.creationService = creationService;
        this.queryService = queryService;
        this.cancellationService = cancellationService;
        this.paymentService = paymentService;
        this.schedules = schedules;
    }

    // 새 결제 주문이나 재사용할 주문을 반환한다. 결제 승인 API는 별도로 호출한다.
    @PostMapping("/{id}/payments")
    public ResponseEntity<PaymentDtos.Order> startPayment(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            @Valid @RequestBody(required = false) PaymentDtos.Start request) {
        var result = paymentService.start(actor, id, request, key);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
                .cacheControl(CacheControl.noStore()).body(result.order());
    }

    // 회원 본인의 예약을 0번 페이지부터 10건씩 반환한다.
    @GetMapping
    public ResponseEntity<PageResponse<ReservationDtos.Summary>> list(
            @AuthenticationPrincipal SessionPrincipal actor, @RequestParam(required = false) Integer page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.list(actor, page));
    }

    // 회원 소유권 또는 비회원 관리 세션의 예약 범위를 확인한 뒤 상세를 반환한다.
    @GetMapping("/{id}")
    public ResponseEntity<ReservationDtos.Detail> detail(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.detail(actor, id));
    }

    // 결제 주문번호로 같은 주문에 묶인 모든 편을 조회한다.
    @GetMapping("/orders/{orderNumber}")
    public ResponseEntity<ReservationDtos.OrderReservations> order(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.order(actor, orderNumber));
    }

    @PostMapping("/orders/{orderNumber}/cancel")
    public ResponseEntity<ReservationDtos.OrderCancellation> cancelOrder(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber,
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody(required = false) ReservationDtos.Cancel request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cancellationService.cancelOrder(actor, orderNumber, request, key));
    }

    // 왕복 주문의 결제는 공유하되 고객이 선택한 한 편만 취소한다.
    @PostMapping("/orders/{orderNumber}/legs/{id}/cancel")
    public ResponseEntity<ReservationDtos.OrderCancellation> cancelOrderLeg(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber,
            @PathVariable("id") Long id, @Valid @RequestBody(required = false) ReservationDtos.Cancel request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cancellationService.cancelOrderLeg(actor, orderNumber, id, request));
    }

    // 변경할 왕복 편만 지정하며 두 편을 지정하면 한 번에 확정된다.
    @PostMapping("/orders/{orderNumber}/changes/schedule")
    public ResponseEntity<com.project.rampway.reservations.service.ReservationScheduleChangeService.RoundTripResult> moveRoundTrip(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber,
            @Valid @RequestBody com.project.rampway.reservations.service.ReservationScheduleChangeService.RoundTripRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schedules.moveRoundTrip(actor, orderNumber, request));
    }

    // 주문을 인증한 회원·비회원이 변경할 왕복 편의 배치 입력을 가져온다.
    @PostMapping("/orders/{orderNumber}/legs/{id}/changes/schedule/vehicle/preview")
    public ResponseEntity<com.project.rampway.reservations.service.ReservationScheduleChangeService.VehicleSchedulePreview> previewRoundVehicleSchedule(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber,
            @PathVariable("id") Long id, @Valid @RequestBody ReservationDtos.LegSelection destination) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(schedules.previewRoundVehicleSchedule(actor, orderNumber, id, destination));
    }

    // 왕복 변경의 차액을 대표 예약 한 건의 추가 결제로 연결한다.
    @PostMapping("/orders/{orderNumber}/changes/schedule/priced")
    public ResponseEntity<com.project.rampway.reservations.dto.ReservationChangeDtos.Result> requestPricedRoundTrip(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("orderNumber") String orderNumber,
            @RequestHeader("Idempotency-Key") java.util.UUID key,
            @Valid @RequestBody com.project.rampway.reservations.service.ReservationScheduleChangeService.PricedRoundTrip request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(schedules.requestPricedRoundTrip(actor, orderNumber, key, request));
    }

    // 두 편을 함께 대기 상태로 저장하고 결제에 사용할 대표 예약을 반환한다.
    @PostMapping("/round-trip")
    public ResponseEntity<ReservationDtos.RoundTripCreated> createRoundTrip(
            @AuthenticationPrincipal SessionPrincipal actor, @Valid @RequestBody ReservationDtos.RoundTripRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(creationService.createRoundTrip(actor, request));
    }

    // 예약 범위에 속한 여객 명단을 반환하고 개인정보가 포함된 응답은 캐시에 저장하지 않는다.
    @GetMapping("/{id}/passengers")
    public ResponseEntity<PageResponse<ReservationDtos.Passenger>> listPassengers(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("id") Long id,
            @RequestParam(name = "page", required = false) Integer page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.listPassengers(actor, id, page));
    }

    // 본인 예약의 차량 명단을 반환하고 번호판이 포함된 응답은 캐시에 저장하지 않는다.
    @GetMapping("/{id}/vehicles")
    public ResponseEntity<PageResponse<ReservationDtos.Vehicle>> listVehicles(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable("id") Long id,
            @RequestParam(name = "page", required = false) Integer page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(queryService.listVehicles(actor, id, page));
    }

    // 예약이 취소된 뒤 결제 상태와 별도로 환불 요청 상태를 반환한다.
    @PostMapping("/{id}/cancel")
    public ResponseEntity<ReservationDtos.Detail> cancel(
            @AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody(required = false) ReservationDtos.Cancel request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(cancellationService.cancel(actor, id, request));
    }

    // 비회원 관리 토큰이 포함될 수 있으므로 생성 응답을 캐시에 저장하지 않는다.
    @PostMapping
    public ResponseEntity<ReservationDtos.Created> create(
            @AuthenticationPrincipal SessionPrincipal actor,
            @Valid @RequestBody ReservationDtos.Create request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(creationService.create(actor, request));
    }
}
