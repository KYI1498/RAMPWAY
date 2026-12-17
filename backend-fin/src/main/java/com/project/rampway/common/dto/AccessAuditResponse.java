package com.project.rampway.common.dto;

import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

// 공통 응답·검증 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record AccessAuditResponse(
        long id,
        long actorId,
        long targetMemberId,
        String action,
        JsonNode beforeValue,
        JsonNode afterValue,
        OffsetDateTime createdAt) {}
