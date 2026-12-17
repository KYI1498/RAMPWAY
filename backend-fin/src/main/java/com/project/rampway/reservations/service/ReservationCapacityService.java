package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.reservations.service.LoadCapacityService.SegmentUsage;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

// 기존 구간 점유량에 새 예약을 더해 선박의 수용 한도를 넘는지 검사한다.
@Service
public class ReservationCapacityService {

    // 백엔드가 확인한 신규 예약의 여객 수, 차량 수와 각각의 중량이다.
    // 예: 여객 2명에 차량 1대를 예약하면 이 수량과 중량이 이용 구간마다 더해진다.
    public record NewLoad(
            int passengerCount,
            int vehicleCount,
            BigDecimal passengerWeightKg,
            BigDecimal vehicleWeightKg
    ) {}

    // 서버에서 확인한 한도다. 차량 중량 한도는 해당 구간의 차량 합계 기준이다.
    // 전체 적재 한도에는 여객·차량·기타 적재 중량이 모두 포함된다.
    public record CapacityLimits(
            int maxPassengers,
            int maxVehicles,
            BigDecimal maxCombinedVehicleWeightKg,
            BigDecimal maxTotalLoadKg
    ) {}

    // 프런트에서 실패 이유를 구분할 수 있도록 판정 코드를 정의한다.
    public enum FailureReason {
        VOYAGE_NOT_BOOKABLE,
        BOARDING_CLOSED,
        SEGMENT_NOT_OPEN,
        PASSENGER_LIMIT_EXCEEDED,
        VEHICLE_COUNT_LIMIT_EXCEEDED,
        SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED,
        VEHICLE_WEIGHT_LIMIT_EXCEEDED,
        TOTAL_LOAD_LIMIT_EXCEEDED
    }

    // 성공하면 실패 정보는 null이고, 실패하면 첫 번째 실패 구간과 이유를 담는다.
    public record CapacityCheck(
            boolean available,
            Long failedSegmentId,
            FailureReason reason
    ) {}

    // 중량이 빠졌거나 0보다 작은지 검사한다. 여객만 예약하면 차량 중량은 0kg이다.
    private boolean invalidWeight(BigDecimal weightKg) {
        return weightKg == null || weightKg.signum() < 0;
    }

    // 어느 구간에서 어떤 한도를 넘었는지 한 곳에서 같은 형식으로 기록한다.
    private CapacityCheck failed(SegmentUsage segment, FailureReason reason) {
        return new CapacityCheck(false, segment.segmentId(), reason);
    }

    // 운항 순서로 정렬된 전체 구간에 신규 예약을 더해 보고, 처음 실패한 구간을 반환한다.
    public CapacityCheck check(
            List<SegmentUsage> segments,
            NewLoad newLoad,
            CapacityLimits limits,
            BigDecimal otherLoadKg
    ) {
        // 검사할 구간이 없거나 신규 인원·차량 수·중량이 잘못되면 계산을 시작하지 않는다.
        if (segments == null || segments.isEmpty()
                || newLoad == null
                || newLoad.passengerCount() < 0
                || newLoad.vehicleCount() < 0
                || invalidWeight(newLoad.passengerWeightKg())
                || invalidWeight(newLoad.vehicleWeightKg())
                || invalidWeight(otherLoadKg)) {
            throw new ApiException(ErrorCode.INVALID_INPUT, "예약 수용량 검사에 필요한 구간과 중량을 확인해 주세요.");
        }

        // 선박 한도는 서버 설정값이다. 설정이 잘못되면 해당 요청을 예약 가능으로 판정할 수 없다.
        if (limits == null
                || limits.maxPassengers() < 0
                || limits.maxVehicles() < 0
                || invalidWeight(limits.maxCombinedVehicleWeightKg())
                || limits.maxTotalLoadKg() == null
                || limits.maxTotalLoadKg().signum() <= 0) {
            throw new IllegalStateException("선박 수용 한도 설정을 확인해 주세요.");
        }

        for (SegmentUsage segment : segments) {
            // 이용 구간 중 하나라도 닫혔거나 취소됐으면 전체 예약을 받을 수 없다.
            if (!"OPEN".equals(segment.segmentStatus())) {
                return failed(segment, FailureReason.SEGMENT_NOT_OPEN);
            }

            // 기존 여객에 신규 여객을 더해 이 구간에서 선박 정원을 넘는지 확인한다.
            int passengerCount = segment.passengerCount() + newLoad.passengerCount();
            if (passengerCount > limits.maxPassengers()) {
                return failed(segment, FailureReason.PASSENGER_LIMIT_EXCEEDED);
            }

            // 기존 차량에 신규 차량을 더해 이 구간에서 차량 대수 한도를 넘는지 확인한다.
            int vehicleCount = segment.vehicleCount() + newLoad.vehicleCount();
            if (vehicleCount > limits.maxVehicles()) {
                return failed(segment, FailureReason.VEHICLE_COUNT_LIMIT_EXCEEDED);
            }

            // 기존 차량과 신규 차량의 중량을 합쳐 차량분에 적용되는 중량 한도와 비교한다.
            BigDecimal vehicleWeight = segment.vehicleWeightKg()
                    .add(newLoad.vehicleWeightKg());

            if (vehicleWeight.compareTo(limits.maxCombinedVehicleWeightKg()) > 0) {
                return failed(segment, FailureReason.VEHICLE_WEIGHT_LIMIT_EXCEEDED);
            }

            // 이 구간의 기존 여객·신규 여객 중량에 차량과 기타 적재 중량을 합산한다.
            // 차량 중량에 이미 포함된 탑승자 중량은 호출 전에 정리해 이중으로 더하지 않는다.
            BigDecimal totalLoad = segment.passengerWeightKg()
                    .add(newLoad.passengerWeightKg())
                    .add(vehicleWeight)
                    .add(otherLoadKg);

            // compareTo 결과가 양수면 한도를 초과한 것이다. 한도와 정확히 같으면 통과한다.
            if (totalLoad.compareTo(limits.maxTotalLoadKg()) > 0) {
                return failed(segment, FailureReason.TOTAL_LOAD_LIMIT_EXCEEDED);
            }
        }

        // 승선 섬에서 하선 섬까지 이용하는 모든 구간이 검사를 통과했다.
        return new CapacityCheck(true, null, null);
    }
}
