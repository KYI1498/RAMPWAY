package com.project.rampway.reservations.dto;

import com.project.rampway.auth.dto.AuthDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import tools.jackson.databind.JsonNode;
import com.project.rampway.payments.dto.PaymentDtos;
import java.math.BigDecimal;

// reservations 도메인의 공개 요청·응답 계약이다.
public final class ReservationDtos {
    private ReservationDtos() {}

    // 프런트 예매 견적 바디의 trips, passengerTypes, vehicles 배열이다.
    public record QuoteRequest(@NotNull @Size(min = 1, max = 2) List<@NotNull @Valid QuoteTrip> trips,
                               @NotNull @Size(max = 100) List<@NotNull @Min(0) @Max(7) Integer> passengerTypes,
                               @NotNull @Size(max = 1) List<@NotNull @Valid QuoteVehicle> vehicles) {}

    // UI 표시 정보와 운영 DB 식별자를 분리해 받아 서버에서 운항을 검증한다.
    public record QuoteTrip(@Size(max = 100) String id, String from, String to, LocalDate date, String departure,
                            String arrival, Boolean surcharge, @NotNull @Positive Long voyageId,
                            @NotNull @Positive Long boardingStopId, @NotNull @Positive Long alightingStopId) {}

    // 차량 운임 분류와 화면 요율 선택 값을 받는다.
    public record QuoteVehicle(String model, @Positive Integer fareClassId,
                               @Min(0) @Max(3) Integer rate, @NotNull @Positive Long vehicleModelId,
                               @Size(max = 30) String fareClassCode) {}

    // 견적 성공 응답은 화면에서 최상위 금액과 편별 요약을 읽는다.
    public record Quote(long passengers, long vehicles, long total, List<Leg> legs) {}

    // 한 편의 여객 금액과 차량별 금액을 함께 반환한다.
    public record Leg(long passengers, long vehicles, List<Long> vehicleAmounts, long discountAmount,
                      long surchargeAmount) {}

    // 예약 상태 코드는 결제 및 환불 상태 코드와 분리한다.
    public enum ReservationStatus { PENDING, CONFIRMED, PARTIALLY_CANCELLED, CANCELLED, EXPIRED, COMPLETED }
    public enum BookingChannel { ONLINE, ONSITE }

    // 실제 예약은 서버가 조회한 항차 및 승하선 기항지 ID로 요청한다.
    public record LegSelection(@NotNull @Positive Long voyageId, @NotNull @Positive Long boardingStopId,
                               @NotNull @Positive Long alightingStopId) {}
    public record Booker(@NotBlank @Size(max = 50) String name, @NotBlank @Size(max = 20) String phoneNumber,
                         @Email @Size(max = 255) String email) {}
    public record PassengerInput(@NotBlank @Size(max = 50) String name, @NotNull @Past LocalDate birthDate,
                                 @NotNull @Min(0) @Max(7) Integer passengerType) {}
    public record VehicleInput(@NotBlank @Size(max = 30) String plateNumber, @Positive Long vehicleModelId,
                               @Positive Long savedVehicleId, @NotNull @Min(0) Integer driverPassengerIndex,
                               @Min(0) @Max(3) Integer rate) {}
    public record Create(@NotNull @Valid LegSelection leg, @NotNull @Valid Booker booker,
                         @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid PassengerInput> passengers,
                         @NotNull @Size(max = 1) List<@NotNull @Valid VehicleInput> vehicles,
                         @Size(max = 128) @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]+")
                         String previewId) {}

    // 비회원 생성 결과에만 해당 예약을 관리할 세션을 함께 내려준다.
    public record Created(Long id, String reservationNumber, ReservationStatus reservationStatus,
                          long totalAmount, Instant expiresAt, AuthDtos.GuestToken guestToken) {}

    // 예약 취소와 결제 환불은 서로 다른 단계로 처리한다.
    public record Cancel(@Size(max = 500) String reason) {}
    public record Passenger(Long id, String name, LocalDate birthDate, String passengerType, String status) {}
    public record Vehicle(Long id, String plateNumber, String vehicleType, String status,
                          Long driverPassengerId, BigDecimal weightKg) {}
    public record StopSummary(Long stopId, Long portId, String portCode, String portName, Instant scheduledAt) {}

    public record GuestLookup(String reservationNumber, ReservationStatus reservationStatus,
                              StopSummary boarding, StopSummary alighting) {}

    // 회원 목록에는 필요한 항차·구간 및 대표 상태만 담는다.
    public record Summary(Long id, String reservationNumber, Long voyageId, StopSummary boarding,
                          StopSummary alighting, long totalAmount, ReservationStatus reservationStatus,
                          PaymentDtos.PaymentStatus paymentStatus, PaymentDtos.RefundStatus refundStatus) {}

    // 왕복 요청의 두 편도는 연결되며 통합 결제 계약은 열지 않는다.
    public record RoundTripRequest(@NotNull @Valid Create outbound, @NotNull @Valid Create inbound) {}
    public record RoundTripResult(Long roundTripRootId, Detail outbound, Detail inbound) {}
    // 왕복 생성 직후에는 대표 예약으로 결제하며 관리 토큰도 한 번만 발급한다.
    public record RoundTripCreated(Long roundTripRootId, Created outbound, Created inbound,
                                   long totalAmount, Instant expiresAt, AuthDtos.GuestToken guestToken) {}

    // 주문 상세에서 하나의 결제와 해당 주문에 포함된 모든 편도를 함께 표시한다.
    public record OrderReservations(String orderNumber, PaymentDtos.Detail payment, List<Detail> reservations) {}
    public record CancelledLeg(Long reservationId, String reservationNumber, ReservationStatus reservationStatus) {}
    public record OrderCancellation(String orderNumber, Instant cancelledAt, List<CancelledLeg> reservations,
                                    PaymentDtos.Refund refund) {}

    // 예약 조회 화면의 기본 정보와 서버에서 계산한 운임 스냅샷이다.
    public record Detail(Long id, String reservationNumber, Long voyageId, Long boardingStopId,
                         Long alightingStopId, ReservationStatus reservationStatus, long totalAmount,
                         BookingChannel bookingChannel, PaymentDtos.PaymentStatus paymentStatus,
                         PaymentDtos.RefundStatus refundStatus, List<PaymentDtos.Detail> payments,
                         List<PaymentDtos.Refund> refunds, StopSummary boarding, StopSummary alighting,
                         JsonNode fareSnapshot, Long roundTripRootId, Instant residentVerifiedAt,
                         Instant expiresAt, Instant confirmedAt, Instant cancelledAt, Instant createdAt) {}
}
