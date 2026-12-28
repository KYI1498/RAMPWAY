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
                               @NotNull @Size(max = 10) List<@NotNull @Valid QuoteVehicle> vehicles) {}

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
    /**
     * 차량 한 대의 입력. 길이·폭·높이·중량은 클라이언트가 보내지 않고 서버 모델 제원을 사용한다.
     * driverPassengerIndex는 같은 요청 passengers 배열의 0부터 시작하는 인덱스이며 DB 승객 ID가 아니다.
     * savedVehicleId를 보내면 본인 소유 여부와 번호판/모델 일치를 확인한다. 다중 차량은 운전자를 중복 선택할 수 없다.
     * rate의 허용 범위 검증과 실제 운임 지원 여부는 별개이며 현재 견적 정책은 기본 요율(0)만 지원한다.
     */
    public record VehicleInput(@NotBlank @Size(max = 30) String plateNumber, @Positive Long vehicleModelId,
                               @Positive Long savedVehicleId, @NotNull @Min(0) Integer driverPassengerIndex,
                               @Min(0) @Max(3) Integer rate) {}
    // vehicles=[]는 여객 전용, 차량 동반은 최대 10대다. previewId는 해당 편의 차량 판정을 그대로 전달한다.
    // 서버는 입력 금액을 받지 않고 최신 운임을 재계산한다. 예약 생성 성공과 결제 완료는 별도 단계다.
    public record Create(@NotNull @Valid LegSelection leg, @NotNull @Valid Booker booker,
                         @NotNull @Size(min = 1, max = 100) List<@NotNull @Valid PassengerInput> passengers,
                         @NotNull @Size(max = 10) List<@NotNull @Valid VehicleInput> vehicles,
                         @Size(max = 128) @jakarta.validation.constraints.Pattern(regexp = "[A-Za-z0-9_-]+")
                         String previewId) {}

    // 단일 및 다중 차량 배치 미리보기의 외부 요청·응답 계약이다.
    // kind=BOOKING/REPLACEMENT/SCHEDULE. 변경 요청은 reservationId 및 필요한 requestId로 저장된 변경 입력을 확인한다.
    // inputFingerprint는 서버가 반환한 정책 식별값이다. 프런트에서 직접 만들거나 수정하지 않는다.
    public record PlacementPreviewRequest(Long voyageId, Long boardingStopId, Long alightingStopId, Long vehicleModelId,
            Integer passengers, String plateNumber, Long savedVehicleId, String kind,
            Long reservationId, java.util.UUID requestId, String inputFingerprint) {}
    // 주의: 여기의 passengers는 인원수(int)이고 Create.passengers는 실제 승객 배열이다.
    // vehicles의 순서·번호판·모델·운전자 인덱스는 이후 Create 요청에서도 동일하게 유지해야 한다.
    public record BatchPlacementPreviewRequest(LegSelection leg, int passengers, List<VehicleInput> vehicles) {}
    // available=true이고 previewId가 있을 때만 다음 단계로 진행한다. HTTP 오류 응답은 별도로 처리한다.
    public record PlacementPreview(boolean available, String previewId) {}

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
    // 왕복 차량 판정은 각 편별로 필요하지만 최초 결제는 roundTripRootId(가는 편)를 기준으로 합산한다.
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
    // 배치 판정의 공개 구간 버전. JSON의 segmentId / revision 필드를 유지한다.
    public record SegmentRevision(Long segmentId, long revision) {}
}
