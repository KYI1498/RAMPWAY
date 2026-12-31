package com.project.rampway.fares.dto;

// fares 도메인의 공개 요청·응답 계약이다.
public final class FareDtos {
    public record VesselFare(Long id, Long vesselId, Long departurePortId, Long arrivalPortId,
                             String fareType, String category, Long amount, String currency,
                             java.time.LocalDate effectiveFrom, java.time.LocalDate effectiveTo) {}
    private FareDtos() {}

    // 노선·유형별 한 운임의 최소 공개 필드다.
    public record Fare(Long id, Long departurePortId, Long arrivalPortId, String fareType, String category,
                       long amount, String status) {}
}
