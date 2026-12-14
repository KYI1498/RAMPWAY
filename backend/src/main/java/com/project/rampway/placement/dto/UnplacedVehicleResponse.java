package com.project.rampway.placement.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.databind.JsonNode;

/** 배치안에서 제외된 예약 차량과 사유 코드를 나타냅니다. */
public record UnplacedVehicleResponse(
        long placementPlanId,
        long reservationVehicleId,
        long voyageId,
        String reasonCode,
        @JsonInclude(JsonInclude.Include.ALWAYS) JsonNode details
) {}
