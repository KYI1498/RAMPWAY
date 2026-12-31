package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.math.BigDecimal;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Vue가 받은 판정 ID로 공통 DB의 AI 판정을 검증한다.
@Component
public class PlacementPreviewVerifier {
    private final PlacementPlanRepository plans;

    public PlacementPreviewVerifier(PlacementPlanRepository plans) {
        this.plans = plans;
    }

    // 예약 서비스가 구간을 잠근 트랜잭션 안에서만 판정 행을 잠그고 검증한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public String verify(Request request) {
        if (request.inputFingerprint() == null || request.segmentRevisions().isEmpty()
                || request.allowedSpacePools().isEmpty()) throw invalid();

        // 숫자 ID와 버전으로 만든 배열을 AI가 실제로 사용한 구간 목록과 대조한다.
        String revisions = request.segmentRevisions().stream()
                .map(segment -> "{\"segmentId\":" + segment.segmentId() + ",\"revision\":" + segment.revision() + "}")
                .collect(Collectors.joining(",", "[", "]"));
        // JSONB 조건 조회와 행 잠금은 기존 JPA 레포지토리에서 처리한다.
        try {
            var results = plans.lockVehiclePreview(request.voyageId(), request.boardingStopId(), request.previewId(),
                    request.alightingStopId(), request.vehicleModelId(), request.lengthMm(), request.widthMm(),
                    request.heightMm(), request.weightKg(), request.inputFingerprint(), revisions);
            // 예약의 고유 판정 ID 인덱스가 같은 DB 결과를 두 예약에서 소비하는 일을 막는다.
            if (results.size() != 1 || results.getFirst() == null
                    || !request.allowedSpacePools().contains(results.getFirst())) throw invalid();
            // 차종 재교체로 예약의 최신 판정 ID가 바뀌어도 이전 판정을 재사용할 수 없게 한다.
            consume(request.previewId());
            return results.getFirst();
        } catch (DataAccessException error) {
            throw new ApiException(ErrorCode.VEHICLE_PREVIEW_UNAVAILABLE);
        }
    }

    // 다중 차량도 단일 차량과 같은 1회 소비 경로를 사용한다. 입력/정책 변경·만료·이미 사용한 판정은 거절한다.
    // MANDATORY는 별도 트랜잭션을 만들지 않고 예약 저장 트랜잭션에 반드시 참여하도록 강제한다.
    @Transactional(propagation = Propagation.MANDATORY)
    public void verifyBatch(String previewId, Long voyageId, Long boardingStopId, String fingerprint) {
        if (previewId == null || fingerprint == null) throw invalid();
        try {
            if (plans.lockBatchPreview(voyageId, boardingStopId, previewId, fingerprint).size() != 1) throw invalid();
            consume(previewId);
        } catch (DataAccessException error) {
            throw new ApiException(ErrorCode.VEHICLE_PREVIEW_UNAVAILABLE);
        }
    }

    // 잠금 조회 후 정확히 한 판정만 갱신되어야 한다. 동시 요청이나 판정 재사용은 이 갱신에서도 방어한다.
    private void consume(String previewId) {
        if (plans.consumePreview(previewId) != 1) throw invalid();
    }

    static ApiException invalid() {
        return new ApiException(ErrorCode.VEHICLE_PREVIEW_INVALID);
    }

    // 최종 예약에서 재계산한 규격과 정책을 AI의 DB 스냅샷과 비교한다.
    public record Request(String previewId, Long voyageId, Long boardingStopId, Long alightingStopId,
                          Long vehicleModelId, int lengthMm, int widthMm, int heightMm, BigDecimal weightKg,
                          String inputFingerprint, java.util.List<String> allowedSpacePools,
                          java.util.List<com.project.rampway.reservations.dto.ReservationDtos.SegmentRevision> segmentRevisions) {
        public Request(String previewId, Long voyageId, Long boardingStopId, Long alightingStopId,
                       Long vehicleModelId, int lengthMm, int widthMm, int heightMm, BigDecimal weightKg) {
            this(previewId, voyageId, boardingStopId, alightingStopId, vehicleModelId, lengthMm, widthMm, heightMm,
                    weightKg, null, java.util.List.of(), java.util.List.of());
        }
    }
}
