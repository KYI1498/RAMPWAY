package com.project.rampway.common.json;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// JPA 저장용 JSON과 HTTP 응답용 JSON을 변환하고 날짜 표현을 일정하게 유지한다.
@Component
public class JpaJson {
    private final ObjectMapper json;
    private final com.fasterxml.jackson.databind.ObjectMapper persistentJson =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);

    // 관리자 응답에 공개하던 필드만 읽고 공용 엔티티의 지연 로딩 관계는 읽지 않는다.
    private static final java.util.Map<Class<?>, java.util.List<String>> ADMIN_FIELDS = java.util.Map.ofEntries(
            java.util.Map.entry(com.project.rampway.reservations.entity.ReservationVehicle.class, java.util.List.of("id", "reservationId", "vehicleId", "vehicleModelId", "plateNumber", "vehicleType", "lengthMm", "widthMm", "heightMm", "weightKg", "actualWeightKg", "status", "yardState", "yardSpaceCode", "scaleCode", "allocatedSpacePool", "actualPosition", "checkedInAt", "loadedAt", "unloadedAt")),
            java.util.Map.entry(com.project.rampway.fares.entity.Fare.class, java.util.List.of("id", "departurePortId", "arrivalPortId", "fareType", "category", "amount", "status", "createdAt", "updatedAt")),
            java.util.Map.entry(com.project.rampway.placement.entity.PlacementJob.class, java.util.List.of("id", "voyageStopId", "voyageId", "previousPlanId", "requestedBy", "status", "inputSnapshot", "rulesVersion", "errorCode", "requestedAt", "startedAt", "finishedAt", "executionMode", "requestSource", "requestKey")),
            java.util.Map.entry(com.project.rampway.placement.entity.PlacementPlan.class, java.util.List.of("id", "voyageStopId", "previousPlanId", "version", "planType", "algorithmVersion", "status", "totalVehicleCount", "totalVehicleWeightKg", "utilizationRate", "score", "inputSnapshot", "validationResult", "createdBy", "approvedBy", "approvedAt", "changeReason", "createdAt", "updatedAt", "voyageId", "vesselId", "jobId", "revision", "rejectedBy", "rejectedAt", "rejectionReason", "executionMode", "candidateRank")),
            java.util.Map.entry(com.project.rampway.plates.entity.PlateLog.class, java.util.List.of("id", "reservationVehicleId", "portId", "recognitionType", "originalPlateNumber", "plateNumber", "detectionConfidence", "ocrConfidence", "qualityDetails", "retryCount", "errorTypes", "status", "imagePath", "correctedPlateNumber", "recognizedAt", "correctedBy", "correctedAt", "processingTimeMs", "retryDetails", "recognitionSessionId", "voyageStopId", "voyageId", "matchedAt", "matchedBy", "correctionHistory")),
            java.util.Map.entry(com.project.rampway.ports.entity.Port.class, java.util.List.of("id", "portCode", "name", "address", "latitude", "longitude", "phoneNumber", "description", "status", "createdAt", "updatedAt", "equipmentConfig")),
            java.util.Map.entry(com.project.rampway.placement.entity.UnplacedVehicle.class, java.util.List.of("placementPlanId", "reservationVehicleId", "voyageId", "reasonCode", "details")),
            java.util.Map.entry(com.project.rampway.vehicles.entity.VehicleModel.class, java.util.List.of("id", "manufacturer", "modelName", "modelYear", "trimName", "vehicleType", "lengthMm", "widthMm", "heightMm", "curbWeightKg", "maxWeightKg", "seatCount", "source", "createdAt", "updatedAt", "fareClassCode", "defaultWeightKg")),
            java.util.Map.entry(com.project.rampway.placement.entity.VehiclePlacement.class, java.util.List.of("id", "placementPlanId", "reservationVehicleId", "vesselDeckId", "xMm", "yMm", "rotationDeg", "lengthMm", "widthMm", "heightMm", "weightKg", "loadingOrder", "unloadingOrder", "isFixed", "isManuallyModified", "createdAt", "updatedAt", "voyageId", "vesselId")),
            java.util.Map.entry(com.project.rampway.vessels.entity.Vessel.class, java.util.List.of("id", "vesselCode", "name", "registrationNumber", "vesselType", "operatorName", "lengthMm", "widthMm", "grossTonnage", "maxPassengers", "maxVehicles", "maxVehicleWeightKg", "maxTotalLoadKg", "description", "imageUrl", "status", "createdAt", "updatedAt", "onlineWeightRatio")),
            java.util.Map.entry(com.project.rampway.vessels.entity.VesselDeck.class, java.util.List.of("id", "vesselId", "deckName", "deckLevel", "lengthMm", "widthMm", "heightMm", "maxWeightKg", "layoutData", "status", "createdAt", "updatedAt", "usableVehicleAreaMm2", "protectedVehicleZones")),
            java.util.Map.entry(com.project.rampway.voyages.entity.Voyage.class, java.util.List.of("id", "vesselId", "voyageNumber", "operationDate", "scheduledDepartureAt", "scheduledArrivalAt", "actualDepartureAt", "actualArrivalAt", "status", "statusReason", "createdAt", "updatedAt", "onlineBookingClosesAt", "vehicleSpacePolicySnapshot")),
            java.util.Map.entry(com.project.rampway.voyages.entity.VoyageSegment.class, java.util.List.of("id", "voyageId", "departureStopId", "arrivalStopId", "segmentOrder", "status", "createdAt", "updatedAt", "arrivalOrder")),
            java.util.Map.entry(com.project.rampway.voyages.entity.VoyageStop.class, java.util.List.of("id", "voyageId", "portId", "stopOrder", "scheduledArrivalAt", "scheduledDepartureAt", "actualArrivalAt", "actualDepartureAt", "boardingAllowed", "alightingAllowed", "reservationDeadlineAt", "boardingDeadlineAt", "status", "createdAt", "updatedAt", "deadlineOverrides")));

    public JpaJson(ObjectMapper json) {
        this.json = json;
    }

    public JsonNode view(Object value) {
        try {
            var fields = value == null ? null : ADMIN_FIELDS.get(org.springframework.util.ClassUtils.getUserClass(value));
            if (fields == null) return json.readTree(persistentJson.writeValueAsString(value));
            var properties = new org.springframework.beans.BeanWrapperImpl(value);
            var result = new java.util.LinkedHashMap<String, Object>();
            fields.forEach(name -> result.put(name, properties.getPropertyValue(name)));
            return json.readTree(persistentJson.writeValueAsString(result));
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("응답 데이터를 변환할 수 없습니다.", failure);
        }
    }

    public com.fasterxml.jackson.databind.JsonNode persist(JsonNode value) {
        if (value == null || value.isNull()) return null;
        try {
            return persistentJson.readTree(value.toString());
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalArgumentException("JSON 형식을 확인해 주세요.", failure);
        }
    }
}
