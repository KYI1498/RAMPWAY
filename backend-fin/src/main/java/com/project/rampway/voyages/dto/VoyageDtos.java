package com.project.rampway.voyages.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.math.BigDecimal;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

// voyages 도메인의 공개 요청·응답 계약이다.
public final class VoyageDtos {
    public record StatusStop(Long portId, String portName, Integer stopSequence) {}

    public record StatusRow(Long voyageId, String voyageNumber, Long vesselId, String vesselName,
                            Long departurePortId, String departurePortName, java.time.Instant departureAt,
                            Long arrivalPortId, String arrivalPortName, java.time.Instant arrivalAt,
                            java.util.List<StatusStop> stops, String status, java.time.Instant statusUpdatedAt) {}
    private VoyageDtos() {}

    // 예매 검색 요청에서 출발지, 목적지, 운항일을 받는다.
    public record Search(String from, String to, @NotNull LocalDate date,
                         @Positive Long departurePortId, @Positive Long arrivalPortId) {}

    // 기존 프런트의 from/to/시간 값과 예약에 필요한 서버 식별자를 함께 제공한다.
    public record Trip(Long id, Long vesselId, String from, String to, LocalDate date,
                       Instant departure, Instant arrival, Long departurePortId, Long arrivalPortId,
                       Long boardingStopId, Long alightingStopId, String status) {}

    // 운항 상세는 선박과 기항 순서를 제공한다.
    public record Detail(Long id, Long vesselId, String vesselName, String voyageNumber, LocalDate date,
                         String status, Instant scheduledDepartureAt, Instant scheduledArrivalAt,
                         Integer maxPassengers, Integer maxVehicles, List<Stop> stops) {}

    // 기항 정보의 도착·출발 시각과 순서다.
    public record Stop(Long id, Long portId, String portName, int stopOrder, Instant arrivalAt, Instant departureAt,
                       boolean boardingAllowed, boolean alightingAllowed, Instant reservationDeadlineAt, String status) {}

    // 인접한 출발·도착 기항지와 구간 상태를 표시한다.
    public record Segment(Long id, Long departureStopId, Long arrivalStopId, int segmentOrder, String status) {}

    // 차량 중량 대신 모델 ID를 받고 예약 중량은 서버에서 확인한다.
    public record AvailabilityRequest(@NotNull @Positive Long voyageId, @NotNull @Positive Long boardingStopId,
                                      @NotNull @Positive Long alightingStopId,
                                      @NotNull @Positive @Max(100) Integer passengers,
                                      @PositiveOrZero @Max(1) Integer vehicles, @Positive Long vehicleModelId,
                                      @jakarta.validation.constraints.Size(max = 30) String plateNumber,
                                      @Positive Long savedVehicleId) {
        public AvailabilityRequest(Long voyageId, Long boardingStopId, Long alightingStopId, Integer passengers,
                                   Integer vehicles, Long vehicleModelId) {
            this(voyageId, boardingStopId, alightingStopId, passengers, vehicles, vehicleModelId, null, null);
        }
    }

    // 잔여량은 요청한 신규 인원과 차량을 차감하기 전의 조회 시점 값이다.
    public record Availability(Long voyageId, Long boardingStopId, Long alightingStopId, boolean available,
                               int remainingPassengers, int remainingVehicles, BigDecimal remainingVehicleWeightKg,
                               Boolean placementAvailable, List<SegmentCapacity> segments,
                               Long failedSegmentId, String failureReason, PreviewContext previewContext) {
        public Availability(Long voyageId, Long boardingStopId, Long alightingStopId, boolean available,
                            int remainingPassengers, int remainingVehicles, BigDecimal remainingVehicleWeightKg,
                            Boolean placementAvailable, List<SegmentCapacity> segments, Long failedSegmentId, String failureReason) {
            this(voyageId, boardingStopId, alightingStopId, available, remainingPassengers, remainingVehicles,
                    remainingVehicleWeightKg, placementAvailable, segments, failedSegmentId, failureReason, null);
        }
    }

    // 브라우저는 자격 증적 없이 AI 판정 범위만 전달한다.
    public record PreviewContext(List<String> allowedSpacePools,
                                 List<com.project.rampway.reservations.service.ReservationSpacePolicy.SegmentRevision> segmentRevisions,
                                 String inputFingerprint) {}
    public record SegmentCapacity(Long segmentId, String status, int remainingPassengers,
                                  int remainingVehicles, BigDecimal remainingVehicleWeightKg,
                                  BigDecimal remainingCombinedVehicleWeightKg, BigDecimal remainingTotalLoadKg) {
        public SegmentCapacity(Long segmentId, String status, int remainingPassengers,
                               int remainingVehicles, BigDecimal remainingVehicleWeightKg) {
            this(segmentId, status, remainingPassengers, remainingVehicles, remainingVehicleWeightKg,
                    remainingVehicleWeightKg, remainingVehicleWeightKg);
        }
    }
}
