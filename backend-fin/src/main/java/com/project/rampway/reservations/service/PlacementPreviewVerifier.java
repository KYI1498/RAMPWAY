package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import java.math.BigDecimal;
import java.util.stream.Collectors;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

// Vue가 받은 판정 ID로 공통 DB의 AI 판정을 검증한다.
@Component
public class PlacementPreviewVerifier {
    private final JdbcTemplate jdbc;

    public PlacementPreviewVerifier(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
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
        // JSONB 키 검사는 JDBC의 바인딩 기호와 구분되는 함수로 표현한다.
        try {
            var results = jdbc.query("""
                    select p.validation_result->>'allocatedSpacePool' as pool
                    from placement_plans p
                    where p.execution_mode = 'VIRTUAL' and p.status = 'DRAFT'
                      and p.voyage_id = ? and p.voyage_stop_id = ?
                      and p.input_snapshot->>'previewId' = ?
                      and p.input_snapshot @> jsonb_build_object(
                          'alightingStopId', ?::bigint, 'vehicleModelId', ?::bigint,
                          'lengthMm', ?::integer, 'widthMm', ?::integer, 'heightMm', ?::integer,
                          'weightKg', ?::numeric, 'inputFingerprint', ?::text)
                      and p.input_snapshot->'segmentRevisions' = ?::jsonb
                      and p.validation_result @> '{"available":true}'::jsonb
                      and not jsonb_exists(p.validation_result, 'consumedAt')
                      and (p.validation_result->>'expiresAt')::timestamptz > clock_timestamp()
                    for update of p
                    """, (row, index) -> row.getString("pool"), request.voyageId(), request.boardingStopId(),
                    request.previewId(), request.alightingStopId(), request.vehicleModelId(), request.lengthMm(),
                    request.widthMm(), request.heightMm(), request.weightKg(), request.inputFingerprint(), revisions);
            // 예약의 고유 판정 ID 인덱스가 같은 DB 결과를 두 예약에서 소비하는 일을 막는다.
            if (results.size() != 1 || results.getFirst() == null
                    || !request.allowedSpacePools().contains(results.getFirst())) throw invalid();
            // 차종 재교체로 예약의 최신 판정 ID가 바뀌어도 이전 판정을 재사용할 수 없게 한다.
            int claimed = jdbc.update("""
                    update placement_plans set validation_result = validation_result
                        || jsonb_build_object('consumedAt', clock_timestamp())
                    where execution_mode = 'VIRTUAL' and input_snapshot->>'previewId' = ?
                      and not jsonb_exists(validation_result, 'consumedAt')
                    """, request.previewId());
            if (claimed != 1) throw invalid();
            return results.getFirst();
        } catch (DataAccessException error) {
            throw new ApiException(ErrorCode.VEHICLE_PREVIEW_UNAVAILABLE);
        }
    }

    static ApiException invalid() {
        return new ApiException(ErrorCode.VEHICLE_PREVIEW_INVALID);
    }

    // 최종 예약에서 재계산한 규격과 정책을 AI의 DB 스냅샷과 비교한다.
    public record Request(String previewId, Long voyageId, Long boardingStopId, Long alightingStopId,
                          Long vehicleModelId, int lengthMm, int widthMm, int heightMm, BigDecimal weightKg,
                          String inputFingerprint, java.util.List<String> allowedSpacePools,
                          java.util.List<ReservationSpacePolicy.SegmentRevision> segmentRevisions) {
        public Request(String previewId, Long voyageId, Long boardingStopId, Long alightingStopId,
                       Long vehicleModelId, int lengthMm, int widthMm, int heightMm, BigDecimal weightKg) {
            this(previewId, voyageId, boardingStopId, alightingStopId, vehicleModelId, lengthMm, widthMm, heightMm,
                    weightKg, null, java.util.List.of(), java.util.List.of());
        }
    }
}
