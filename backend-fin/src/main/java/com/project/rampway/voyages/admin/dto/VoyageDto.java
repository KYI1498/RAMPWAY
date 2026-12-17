package com.project.rampway.voyages.admin.dto;

import java.time.Instant;
import java.time.LocalDate;

// 운항 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class VoyageDto {
    private VoyageDto() {}

    public record Write(
            Long vesselId,
            String voyageNumber,
            LocalDate operationDate,
            Instant scheduledDepartureAt,
            Instant scheduledArrivalAt) {}
}
