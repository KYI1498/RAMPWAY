package com.project.rampway.placement.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;

// 차량 배치 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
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
        String executionMode) {}
