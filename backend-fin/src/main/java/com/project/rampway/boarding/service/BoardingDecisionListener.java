package com.project.rampway.boarding.service;

import com.project.rampway.boarding.dto.BoardingCallDto.RampChanged;
import com.project.rampway.boarding.dto.BoardingCallDto.Result;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import java.util.Locale;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
public class BoardingDecisionListener {
    private final BoardingCallService calls;
    private final PlateLogRepository plates;
    private final VehicleOperationService operations;
    private final PlacementService placement;

    public BoardingDecisionListener(BoardingCallService calls, PlateLogRepository plates,
            VehicleOperationService operations, PlacementService placement) {
        this.calls = calls;
        this.plates = plates;
        this.operations = operations;
        this.placement = placement;
    }

    @org.springframework.transaction.event.TransactionalEventListener
    public void afterRampChange(RampChanged event) {
        calls.rampChanged(event);
    }

    public Result decide(long actor, long stop, long vehicle, boolean noShow) {
        var context = calls.claimDecision(actor, stop, vehicle);
        Long pendingPlan = null;
        try {
            String key = "field-boarding-" + stop + "-" + vehicle;
            var phase = context.call().phase();
            boolean thirdCall = phase == BoardingCallPhase.REMINDER_2
                    || phase == BoardingCallPhase.NO_SHOW_ALERTED;
            if (noShow && !thirdCall) throw new AdminRequestException(HttpStatus.CONFLICT,
                    "BOARDING_CALL_CHANGED", "3회 안내 후 미탑승 여부를 확인해 주세요.");
            if (!noShow) {
                var expected = normalize(context.call().plateNumber());
                boolean recognized = !expected.isBlank()
                        && plates.findBoardingRecognitions(stop, vehicle, context.call().calledAt(), expected,
                                PageRequest.of(0, 20)).stream()
                        .anyMatch(log -> "LOADING".equals(log.getRecognitionType())
                                && "SUCCESS".equals(log.getStatus())
                                && Long.valueOf(vehicle).equals(log.getReservationVehicleId())
                                && log.getRecognizedAt() != null
                                && !log.getRecognizedAt().isBefore(context.call().calledAt())
                                && expected.equals(normalize(log.getCorrectedPlateNumber() == null
                                        ? log.getPlateNumber() : log.getCorrectedPlateNumber())));
                // 재안내 종료 후 현장 관리자의 탑승 확인은 수동 판정으로 처리한다.
                if (!recognized && !thirdCall) throw new AdminRequestException(HttpStatus.CONFLICT,
                        "BOARDING_PLATE_REQUIRED", "현재 호출 이후 이 차량과 연결된 승선 번호판 인식 기록을 확인해 주세요.");
                operations.complete(VehicleOperation.LOAD, actor, vehicle, stop, key);
                calls.recordUpdate(stop, context.call(), "BOARDED", null, null);
                return new Result("BOARDED", null);
            }
            operations.fieldNoShow(actor, vehicle, stop, key);
            pendingPlan = context.planId();
            try {
                var result = placement.recommend(context.operator(), stop, PlacementService.Mode.REARRANGEMENT);
                long job = result.path("job").path("id").asLong();
                var candidates = result.path("candidates");
                Long plan = candidates.isArray() && !candidates.isEmpty() ? candidates.get(0).path("id").asLong() : null;
                calls.recordUpdate(stop, context.call(), "REPLAN_DRAFT", job, plan);
                return new Result("REPLAN_DRAFT", job);
            } catch (RuntimeException failure) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("노쇼 재배치 실패: 기항지 {}", stop, failure);
                calls.recordUpdate(stop, context.call(), "REPLAN_FAILED", null, null);
                return new Result("REPLAN_FAILED", null);
            }
        } finally {
            calls.finishDecision(stop, pendingPlan);
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.replaceAll("[\\s\\p{Z}-]", "").toUpperCase(Locale.ROOT);
    }
}
