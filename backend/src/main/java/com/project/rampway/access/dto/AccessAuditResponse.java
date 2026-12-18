package com.project.rampway.access.dto;

import tools.jackson.databind.JsonNode;

import java.time.OffsetDateTime;

/** 권한과 담당 배정의 변경 전후 값과 수행자를 반환합니다. */
public record AccessAuditResponse(long id, long actorId, long targetMemberId, String action,
                                  JsonNode beforeValue, JsonNode afterValue, OffsetDateTime createdAt) {
}
