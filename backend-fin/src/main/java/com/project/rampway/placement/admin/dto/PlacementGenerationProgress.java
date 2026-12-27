package com.project.rampway.placement.admin.dto;

// 배치 엔진이 제공하지 않는 진행률은 추정하지 않는다.
public record PlacementGenerationProgress(
        long id,
        long voyageStopId,
        String status,
        int vehicleCount,
        String errorCode,
        String requestedAt,
        String startedAt,
        String finishedAt,
        tools.jackson.databind.JsonNode failureDetails) {
    public static PlacementGenerationProgress from(PlacementJobResponse job) {
        return from(job, null);
    }
    public static PlacementGenerationProgress from(PlacementJobResponse job, tools.jackson.databind.JsonNode details) {
        var vehicles = job.inputSnapshot() == null ? null : job.inputSnapshot().path("vehicles");
        return new PlacementGenerationProgress(
                job.id(), job.voyageStopId(), job.status(),
                vehicles != null && vehicles.isArray() ? vehicles.size() : 0,
                job.errorCode(), job.requestedAt(), job.startedAt(), job.finishedAt(), details);
    }
}
