package com.project.rampway.access.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

/** 선박과 기항지 담당 배정의 대상·기간을 반환합니다. */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AssignmentResponse(long id, long memberId, Long vesselId, Long voyageStopId,
                                 Long voyageId, String voyageNumber, String portName, Integer stopOrder,
                                 long assignedBy, OffsetDateTime assignedAt, OffsetDateTime endedAt) {
}
