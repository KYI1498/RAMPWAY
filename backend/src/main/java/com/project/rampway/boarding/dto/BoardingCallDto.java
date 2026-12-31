package com.project.rampway.boarding.dto;

import com.project.rampway.boarding.service.BoardingCallPhase;
import java.time.Instant;

public final class BoardingCallDto {
    private BoardingCallDto() {}

    public record Call(long vehicleId, int loadingOrder, String plateNumber, Instant calledAt,
                       BoardingCallPhase phase, Instant nextAt) {}
    public record State(Call current) {}
    public record RampChanged(long stop, long actor, boolean open) {}
    public record Alert(long stopId, Call current, java.time.LocalDate operationDate) {}
    public record Decision(Call call, long planId, long operator) {}
    public record Result(String status, Long placementJobId) {}
    public record Update(long stopId, long vehicleId, String plateNumber, String status,
                         Long placementJobId, Long placementPlanId, Instant occurredAt) {}
}
