package com.project.rampway.reservations.dto;

import com.project.rampway.reservations.dto.ReservationDtos.PassengerInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// 예약의 여객 추가·감소, 차량 교체, 편도·왕복 일정 변경에 사용하는 HTTP 요청·응답 계약이다.
public final class ReservationChangeDtos {
    private ReservationChangeDtos() {}

    public record Change(@NotNull @Size(min = 1, max = 100)
                         List<@NotNull @Valid PassengerInput> additionalPassengers) {}
    public record Pay(@NotNull UUID changeId) {}
    public record Result(UUID changeId, Long reservationId, String status, long previousAmount,
                         long newAmount, long additionalAmount, Instant expiresAt) {}

    // 차량 교체·일정 변경·여객 감소의 HTTP 계약. 서비스 내부 계산 모델과 분리한다.
    // 다중 차량에서는 reservationVehicleId가 필수이며 단일 차량은 생략할 수 있다.
    public record VehicleChangeInput(@NotNull @Positive Long vehicleModelId, @NotBlank @Size(max = 30) String plateNumber,
                               @Positive Long savedVehicleId, @Positive Long reservationVehicleId) {
        public VehicleChangeInput(Long vehicleModelId, String plateNumber, Long savedVehicleId) {
            this(vehicleModelId, plateNumber, savedVehicleId, null);
        }
    }

    public record VehicleChangeConfirm(@NotNull UUID requestId, @NotBlank @Size(max = 128) @Pattern(regexp = "[A-Za-z0-9_-]+") String previewId) {}

    public record VehicleChangePreview(UUID requestId, Long replacedVehicleId, List<String> allowedSpacePools,
                          List<ReservationDtos.SegmentRevision> segmentRevisions, String inputFingerprint) {}

    // PENDING_PAYMENT는 차액 결제 대기, APPLIED는 교체 적용 완료 상태다.
    public record VehicleChangeResult(UUID changeId, String status, long newTotalAmount, long refundAmount, long additionalAmount) {}

    public record SchedulePricedLeg(@Valid @NotNull ReservationDtos.LegSelection destination,
                            @Size(max = 128)
                            @Pattern(regexp = "[A-Za-z0-9_-]+") String previewId) {}

    public record SchedulePricedRoundTrip(@Valid SchedulePricedLeg outbound, @Valid SchedulePricedLeg inbound) {}

    // batchPreviewId가 있으면 그대로 사용하고, 없으면 기존 단일 차량 판정 흐름을 사용한다.
    public record VehicleSchedulePreview(Long vehicleModelId,
            com.project.rampway.voyages.dto.VoyageDtos.PreviewContext previewContext, String batchPreviewId) {}

    public record ScheduleResult(Long reservationId, Long voyageId, String status) {}

    public record ScheduleRoundTripRequest(@Valid ReservationDtos.LegSelection outbound,
                                   @Valid ReservationDtos.LegSelection inbound) {}

    public record ScheduleRoundTripResult(ScheduleResult outbound, ScheduleResult inbound) {}

    // 남은 여객의 운전자 교체가 필요한 경우에만 replacementDriverId를 받는다.
    public record PassengerReductionRequest(@NotNull @Size(min = 1, max = 100) List<@NotNull @Positive Long> passengerIds,
                          @Positive Long replacementDriverId) {}

    public record PassengerReductionResult(long refundAmount, long newTotalAmount) {}

    public record VehicleScheduleRequest(
            @NotNull @Valid
            ReservationDtos.LegSelection destination,
            @NotBlank @Size(max = 128)
            @Pattern(regexp = "[A-Za-z0-9_-]+") String previewId) {}
}
