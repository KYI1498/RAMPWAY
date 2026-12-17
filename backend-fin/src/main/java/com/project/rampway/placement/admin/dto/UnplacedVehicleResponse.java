package com.project.rampway.placement.admin.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import tools.jackson.databind.JsonNode;

// 차량 배치 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record UnplacedVehicleResponse(
        long placementPlanId,
        long reservationVehicleId,
        long voyageId,
        String reasonCode,
        @JsonInclude(JsonInclude.Include.ALWAYS) JsonNode details) {}
