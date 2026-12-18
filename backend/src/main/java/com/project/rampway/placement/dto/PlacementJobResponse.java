package com.project.rampway.placement.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

/** 동기·비동기 배치 작업의 실행 방식, 상태 및 처리 시각을 나타냅니다. */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record PlacementJobResponse(
        long id,
        long voyageStopId,
        long voyageId,
        Long previousPlanId,
        long requestedBy,
        String status,
        JsonNode inputSnapshot,
        String rulesVersion,
        String errorCode,
        String requestedAt,
        String startedAt,
        String finishedAt,
        String executionMode
) {}
