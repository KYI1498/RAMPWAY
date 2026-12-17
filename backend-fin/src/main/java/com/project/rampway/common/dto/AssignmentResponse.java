package com.project.rampway.common.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.OffsetDateTime;

// 공통 응답·검증 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AssignmentResponse(
        long id,
        long memberId,
        Long vesselId,
        Long voyageStopId,
        Long voyageId,
        String voyageNumber,
        String portName,
        Integer stopOrder,
        long assignedBy,
        OffsetDateTime assignedAt,
        OffsetDateTime endedAt) {}
