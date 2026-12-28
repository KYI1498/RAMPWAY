package com.project.rampway.placement.admin.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.JsonNode;

// placement 도메인의 공개 요청·응답 계약이다.
public final class PlacementDtos {
    private PlacementDtos() {}

    // 수동 배치 수정 계약의 좌표 단위는 mm이고 회전은 0도로 고정한다.
    public record Position(@NotNull @Positive Long deckId, @NotNull Integer xMm, @NotNull Integer yMm,
                           Integer rotationDeg, @NotNull Boolean isFixed,
                           Integer loadingOrder, Integer unloadingOrder, @NotNull @Positive Integer revision) {
        public Position {
            rotationDeg = 0;
        }
    }

    // 배치안 조회에 버전, 후보 순위, 검증 결과를 제공한다.
    public record Plan(Long id, int version, int revision, String executionMode, Short candidateRank,
                       BigDecimal score, BigDecimal utilizationRate, List<Position> placements,
                       JsonNode validationResult) {}

    // 차량 예약 공간 정책을 관리자 화면에 전달하는 조회 응답이다.
    public record WhitelistSpaceStatus(long voyageId, long stopId, String portName, Long segmentId,
                                       long totalUsableAreaMm2, long allocatedAreaMm2, long usedAreaMm2,
                                       long protectedRemainingAreaMm2, long releasedUnusedAreaMm2,
                                       BigDecimal allocatedRatioPercent, BigDecimal usedOfAllocationPercent,
                                       BigDecimal protectedRemainingPercent, BigDecimal releasedUnusedPercent,
                                       boolean released, Instant releasedAt, boolean hasOutboundSegment) {}

    public record PoolSummary(String pool, int policyPercent, long reservedAreaMm2, long usedAreaMm2,
                              long loadedCount, long reservedCount, long releasedToGeneralAreaMm2,
                              long transferredInAreaMm2, long effectiveAreaMm2, long remainingAreaMm2,
                              BigDecimal usedPercent) {}

    public record AreaSummary(long segmentId, long usableAreaMm2, long whitelistAreaMm2,
                              long whitelistUsedMm2, long protectedAreaMm2, boolean released,
                              List<PoolSummary> pools) {}
}
