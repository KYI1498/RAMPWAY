package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.reservations.dto.ReservationDtos.LegSelection;
import com.project.rampway.reservations.service.LoadCapacityService.SegmentUsage;
import com.project.rampway.reservations.service.ReservationCapacityService.CapacityLimits;
import com.project.rampway.reservations.service.ReservationCapacityService.NewLoad;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.service.CustomerVoyageVisibility;
import java.math.BigDecimal;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 입력에서 서버 기준 적재량을 계산하고 사전 조회 응답을 만든다.
@Service
@Transactional(readOnly = true)
public class ReservationAvailabilityQueryService {
    private static final Logger log = LoggerFactory.getLogger(ReservationAvailabilityQueryService.class);

    private final VoyageRepository voyageRepository;
    private final VehicleModelRepository vehicleModelRepository;
    private final ReservationLoadProperties loadProperties;
    private final VesselLoadPolicyResolver loadPolicy;
    private final ReservationAvailabilityService availabilityService;
    private final CustomerVoyageVisibility visibility;

    public ReservationAvailabilityQueryService(
            VoyageRepository voyageRepository,
            VehicleModelRepository vehicleModelRepository,
            ReservationLoadProperties loadProperties,
            VesselLoadPolicyResolver loadPolicy,
            ReservationAvailabilityService availabilityService,
            CustomerVoyageVisibility visibility
    ) {
        this.voyageRepository = voyageRepository;
        this.vehicleModelRepository = vehicleModelRepository;
        this.loadProperties = loadProperties;
        this.loadPolicy = loadPolicy;
        this.availabilityService = availabilityService;
        this.visibility = visibility;
    }

    // 조회에서는 신규 인원이나 차량을 더하지 않고 현재 구간의 잔여량만 계산한다.
    public VoyageDtos.Availability getRemainingCapacity(Long voyageId, Long boardingStopId, Long alightingStopId) {
        return getAvailability(new VoyageDtos.AvailabilityRequest(voyageId, boardingStopId, alightingStopId, 0, 0, null));
    }

    // 항차에 배정된 선박의 정원과 서버가 확인한 중량 설정으로 신규 예약을 검사한다.
    public VoyageDtos.Availability getAvailability(VoyageDtos.AvailabilityRequest request) {
        return getAvailability(request, null);
    }

    // 교체는 같은 예약에 실린 기존 차량 한 대를 빼고 차량 용량을 다시 계산한다.
    public VoyageDtos.Availability getAvailability(VoyageDtos.AvailabilityRequest request, Long replacedVehicleId) {
        return getAvailability(request, replacedVehicleId, false);
    }

    // 현장 접수는 온라인 마감 경과만으로 닫지 않는다. 승선/출항 마감과 정원·중량 한도는 계속 적용한다.
    public VoyageDtos.Availability getOnsiteAvailability(VoyageDtos.AvailabilityRequest request) {
        return getAvailability(request, null, true);
    }

    // 이 내부 조회는 모델 한 대 기준이다. 다중 차량 합계와 누적 공간은 BatchVehicleBookingService가 검사한다.
    // 응답 remaining 값은 신규 요청을 빼기 전의 잔여량이므로 프런트에서 이미 확보된 자리로 취급하지 않는다.
    private VoyageDtos.Availability getAvailability(VoyageDtos.AvailabilityRequest request, Long replacedVehicleId, boolean onsite) {
        int vehicles = request.vehicles() == null ? 0 : request.vehicles();
        Long modelId = request.vehicleModelId();
        if ((vehicles == 1) != (modelId != null)) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "차량 대수와 모델을 확인해 주세요.");
        }

        var voyage = voyageRepository.findById(request.voyageId())
                .filter(row -> !visibility.isHidden(row))
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404, "요청한 항차를 찾을 수 없습니다."));
        var vessel = voyage.getVesselIdReference();
        BigDecimal passengerWeight = loadProperties.passengerWeightKg();
        BigDecimal otherLoad = loadProperties.otherLoadKg();
        // 설정 누락을 만선과 구분하고 운영 로그에는 식별자와 누락 항목만 기록한다.
        if (request.passengers() > 0 && !positive(passengerWeight))
            throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "passenger-weight-kg");
        BigDecimal vehicleLimit = loadPolicy.combinedVehicleLimit(voyage);
        if (!positive(vehicleLimit))
            throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "max-combined-vehicle-weight-kg");
        if (otherLoad == null || otherLoad.signum() < 0)
            throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "other-load-kg");
        if (!positive(vessel.getMaxTotalLoadKg()) || vessel.getMaxPassengers() == null
                || vessel.getMaxPassengers() < 0 || vessel.getMaxVehicles() == null || vessel.getMaxVehicles() < 0)
            throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "vessel-capacity");

        BigDecimal vehicleWeight = BigDecimal.ZERO;
        if (modelId != null) {
            var model = vehicleModelRepository.findById(modelId).orElseThrow(() ->
                    new ApiException(ErrorCode.HTTP_404, "요청한 차량 모델을 찾을 수 없습니다."));
            // 계근 전에는 선택한 차량 모델의 DB 최대 중량으로 구간 점유량을 계산한다.
            vehicleWeight = model.getMaxWeightKg();
            if (!positive(vehicleWeight))
                throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "vehicle-model.max-weight-kg");
            if (!positive(vessel.getMaxVehicleWeightKg()))
                throw missingConfiguration(request.voyageId(), vessel.getId(), modelId, "vessel.max-vehicle-weight-kg");
        }

        var limits = new CapacityLimits(vessel.getMaxPassengers(), vessel.getMaxVehicles(),
                vehicleLimit, vessel.getMaxTotalLoadKg());
        // 잔여량 조회에는 신규 여객이 없으므로 여객 한 명의 기준 중량도 필요하지 않다.
        BigDecimal newPassengerWeight = request.passengers() == 0 ? BigDecimal.ZERO
                : passengerWeight.multiply(BigDecimal.valueOf(request.passengers()));
        var newLoad = new NewLoad(request.passengers(), vehicles, newPassengerWeight, vehicleWeight);
        var leg = new LegSelection(request.voyageId(), request.boardingStopId(), request.alightingStopId());
        var result = onsite ? availabilityService.inspect(leg, newLoad, limits, otherLoad, null, true)
                : replacedVehicleId == null
                ? availabilityService.inspect(leg, newLoad, limits, otherLoad)
                : availabilityService.inspect(leg, newLoad, limits, otherLoad, replacedVehicleId);

        // 아직 신규 요청이 저장되지 않았으므로 기존 예약만 차감한 잔여량을 표시한다.
        var segments = result.segments().stream()
                .map(segment -> remaining(segment, limits, otherLoad))
                .toList();
        var check = result.check();
        // 새 차량 한 대의 예상 중량은 차량 합계 한도와 별도로 선박의 개별 차량 한도와 비교한다.
        if (check.available() && modelId != null && vehicleWeight.compareTo(vessel.getMaxVehicleWeightKg()) > 0) {
            check = new ReservationCapacityService.CapacityCheck(false, null,
                    ReservationCapacityService.FailureReason.SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED);
        }

        // 여러 구간을 이용할 때는 가장 적게 남은 구간을 전체 예약의 기준으로 표시한다.
        return new VoyageDtos.Availability(leg.voyageId(), leg.boardingStopId(), leg.alightingStopId(),
                check.available(),
                segments.stream().mapToInt(VoyageDtos.SegmentCapacity::remainingPassengers).min().orElse(0),
                segments.stream().mapToInt(VoyageDtos.SegmentCapacity::remainingVehicles).min().orElse(0),
                segments.stream().map(VoyageDtos.SegmentCapacity::remainingVehicleWeightKg)
                        .min(BigDecimal::compareTo).orElse(BigDecimal.ZERO),
                null, segments, check.failedSegmentId(), check.reason() == null ? null : check.reason().name());
    }

    // 차량분 중량 한도와 전체 적재 중량 한도 중 더 적게 남은 값을 반환한다.
    private VoyageDtos.SegmentCapacity remaining(SegmentUsage segment, CapacityLimits limits, BigDecimal otherLoadKg) {
        if (!"OPEN".equals(segment.segmentStatus())) {
            return new VoyageDtos.SegmentCapacity(segment.segmentId(), segment.segmentStatus(), 0, 0, BigDecimal.ZERO);
        }
        BigDecimal vehicleBudget = limits.maxCombinedVehicleWeightKg().subtract(segment.vehicleWeightKg());
        BigDecimal totalBudget = limits.maxTotalLoadKg().subtract(segment.passengerWeightKg())
                .subtract(segment.vehicleWeightKg()).subtract(otherLoadKg);
        return new VoyageDtos.SegmentCapacity(segment.segmentId(), segment.segmentStatus(),
                Math.max(0, limits.maxPassengers() - segment.passengerCount()),
                Math.max(0, limits.maxVehicles() - segment.vehicleCount()),
                vehicleBudget.min(totalBudget).max(BigDecimal.ZERO),
                vehicleBudget.max(BigDecimal.ZERO), totalBudget.max(BigDecimal.ZERO));
    }

    private boolean positive(BigDecimal weight) {
        return weight != null && weight.signum() > 0;
    }

    // 중량 기준 미설정을 만선으로 안내하지 않는다.
    private ApiException missingConfiguration(Long voyageId, Long vesselId, Long modelId, String field) {
        log.warn("예약 수용량 설정 확인 필요: voyageId={}, vesselId={}, vehicleModelId={}, field={}",
                voyageId, vesselId, modelId, field);
        return new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
    }
}
