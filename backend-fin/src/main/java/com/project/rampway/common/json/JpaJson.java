package com.project.rampway.common.json;

import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.fares.entity.Fare;
import com.project.rampway.placement.entity.PlacementJob;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.entity.UnplacedVehicle;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.plates.entity.PlateLog;
import com.project.rampway.ports.entity.Port;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.vessels.entity.VesselDeck;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.voyages.entity.VoyageStop;

import org.hibernate.Hibernate;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// JPA 저장용 JSON과 HTTP 응답용 JSON을 변환한다.
@Component
public class JpaJson {

    private final ObjectMapper json;

    // DB 저장용 JSON 변환 및 날짜 표현을 관리한다.
    private final com.fasterxml.jackson.databind.ObjectMapper persistentJson =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS
                    );

    // 관리자 응답에 필요한 필드만 공개하고 지연 로딩 관계는 읽지 않는다.
    private static final Map<Class<?>, List<String>> ADMIN_FIELDS =
            Map.ofEntries(

                    // 예약 차량
                    Map.entry(
                            ReservationVehicle.class,
                            List.of(
                                    "id", "reservationId", "vehicleId",
                                    "vehicleModelId", "plateNumber", "vehicleType",
                                    "lengthMm", "widthMm", "heightMm",
                                    "weightKg", "actualWeightKg", "status",
                                    "yardState", "yardSpaceCode", "scaleCode",
                                    "allocatedSpacePool", "actualPosition",
                                    "checkedInAt", "loadedAt", "unloadedAt"
                            )
                    ),

                    // 운임
                    Map.entry(
                            Fare.class,
                            List.of(
                                    "id", "departurePortId", "arrivalPortId",
                                    "fareType", "category", "amount",
                                    "status", "createdAt", "updatedAt"
                            )
                    ),

                    // 배치 작업
                    Map.entry(
                            PlacementJob.class,
                            List.of(
                                    "id", "voyageStopId", "voyageId",
                                    "previousPlanId", "requestedBy", "status",
                                    "inputSnapshot", "rulesVersion", "errorCode",
                                    "requestedAt", "startedAt", "finishedAt",
                                    "executionMode", "requestSource", "requestKey"
                            )
                    ),

                    // 배치 계획
                    Map.entry(
                            PlacementPlan.class,
                            List.of(
                                    "id", "voyageStopId", "previousPlanId",
                                    "version", "planType", "algorithmVersion",
                                    "status", "totalVehicleCount",
                                    "totalVehicleWeightKg", "utilizationRate",
                                    "score", "inputSnapshot", "validationResult",
                                    "createdBy", "approvedBy", "approvedAt",
                                    "changeReason", "createdAt", "updatedAt",
                                    "voyageId", "vesselId", "jobId", "revision",
                                    "rejectedBy", "rejectedAt", "rejectionReason",
                                    "executionMode", "candidateRank"
                            )
                    ),

                    // 번호판 인식 기록
                    Map.entry(
                            PlateLog.class,
                            List.of(
                                    "id", "reservationVehicleId", "portId",
                                    "recognitionType", "originalPlateNumber",
                                    "plateNumber", "detectionConfidence",
                                    "ocrConfidence", "qualityDetails",
                                    "retryCount", "errorTypes", "status",
                                    "imagePath", "correctedPlateNumber",
                                    "recognizedAt", "correctedBy", "correctedAt",
                                    "processingTimeMs", "retryDetails",
                                    "recognitionSessionId", "voyageStopId",
                                    "voyageId", "matchedAt", "matchedBy",
                                    "correctionHistory"
                            )
                    ),

                    // 항구
                    Map.entry(
                            Port.class,
                            List.of(
                                    "id", "portCode", "name", "address",
                                    "latitude", "longitude", "phoneNumber",
                                    "description", "status", "createdAt",
                                    "updatedAt", "equipmentConfig"
                            )
                    ),

                    // 미배치 차량
                    Map.entry(
                            UnplacedVehicle.class,
                            List.of(
                                    "placementPlanId", "reservationVehicleId",
                                    "voyageId", "reasonCode", "details"
                            )
                    ),

                    // 표준 차량 제원
                    Map.entry(
                            VehicleModel.class,
                            List.of(
                                    "id", "manufacturer", "modelName",
                                    "modelYear", "trimName", "vehicleType",
                                    "lengthMm", "widthMm", "heightMm",
                                    "curbWeightKg", "maxWeightKg", "seatCount",
                                    "source", "createdAt", "updatedAt",
                                    "fareClassCode", "defaultWeightKg"
                            )
                    ),

                    // 차량 배치 정보
                    Map.entry(
                            VehiclePlacement.class,
                            List.of(
                                    "id", "placementPlanId",
                                    "reservationVehicleId", "vesselDeckId",
                                    "xMm", "yMm", "rotationDeg",
                                    "lengthMm", "widthMm", "heightMm",
                                    "weightKg", "loadingOrder", "unloadingOrder",
                                    "isFixed", "isManuallyModified",
                                    "createdAt", "updatedAt",
                                    "voyageId", "vesselId"
                            )
                    ),

                    // 선박 및 선박 장비 설정
                    Map.entry(
                            Vessel.class,
                            List.of(
                                    "id", "vesselCode", "name",
                                    "registrationNumber", "vesselType",
                                    "operatorName", "lengthMm", "widthMm", "depthMm",
                                    "grossTonnage", "maxPassengers",
                                    "maxVehicles", "maxVehicleWeightKg",
                                    "maxTotalLoadKg", "description",
                                    "imageUrl", "status", "createdAt",
                                    "updatedAt", "onlineWeightRatio",
                                    "equipmentConfig"
                            )
                    ),

                    // 선박 갑판
                    Map.entry(
                            VesselDeck.class,
                            List.of(
                                    "id", "vesselId", "deckName", "deckLevel",
                                    "lengthMm", "widthMm", "heightMm",
                                    "maxWeightKg", "layoutData", "status",
                                    "createdAt", "updatedAt",
                                    "usableVehicleAreaMm2",
                                    "protectedVehicleZones"
                            )
                    ),

                    // 운항
                    Map.entry(
                            Voyage.class,
                            List.of(
                                    "id", "vesselId", "voyageNumber",
                                    "operationDate", "scheduledDepartureAt",
                                    "scheduledArrivalAt", "actualDepartureAt",
                                    "actualArrivalAt", "status", "statusReason",
                                    "createdAt", "updatedAt",
                                    "onlineBookingClosesAt",
                                    "vehicleSpacePolicySnapshot"
                            )
                    ),

                    // 운항 구간
                    Map.entry(
                            VoyageSegment.class,
                            List.of(
                                    "id", "voyageId", "departureStopId",
                                    "arrivalStopId", "segmentOrder",
                                    "status", "createdAt", "updatedAt",
                                    "arrivalOrder"
                            )
                    ),

                    // 운항 기항지
                    Map.entry(
                            VoyageStop.class,
                            List.of(
                                    "id", "voyageId", "portId", "stopOrder",
                                    "scheduledArrivalAt", "scheduledDepartureAt",
                                    "actualArrivalAt", "actualDepartureAt",
                                    "boardingAllowed", "alightingAllowed",
                                    "reservationDeadlineAt", "boardingDeadlineAt",
                                    "status", "createdAt", "updatedAt",
                                    "deadlineOverrides"
                            )
                    )
            );

    // 생성자 주입
    public JpaJson(ObjectMapper json) {
        this.json = json;
    }

    // Entity 및 일반 객체를 HTTP 응답용 JSON으로 변환한다.
    public JsonNode view(Object value) {
        try {
            // Hibernate 프록시를 실제 Entity 객체로 변환한다.
            Object target = value == null
                    ? null
                    : Hibernate.unproxy(value);

            // 실제 Entity 클래스에 등록된 공개 필드를 조회한다.
            List<String> fields = target == null
                    ? null
                    : ADMIN_FIELDS.get(ClassUtils.getUserClass(target));

            // 별도로 등록된 필드 목록이 없는 객체는 기존 방식으로 변환한다.
            if (fields == null) {
                return json.readTree(
                        persistentJson.writeValueAsString(target)
                );
            }

            // 등록된 필드만 읽어 응답 데이터를 구성한다.
            BeanWrapperImpl properties = new BeanWrapperImpl(target);

            Map<String, Object> result = new LinkedHashMap<>();

            fields.forEach(
                    name -> result.put(
                            name,
                            properties.getPropertyValue(name)
                    )
            );

            return json.readTree(
                    persistentJson.writeValueAsString(result)
            );

        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException(
                    "응답 데이터를 변환할 수 없습니다.",
                    failure
            );
        }
    }

    // HTTP 요청용 JSON을 JPA 및 PostgreSQL JSONB 저장용으로 변환한다.
    public com.fasterxml.jackson.databind.JsonNode persist(JsonNode value) {

        if (value == null || value.isNull()) {
            return null;
        }

        try {
            return persistentJson.readTree(value.toString());

        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalArgumentException(
                    "JSON 형식을 확인해 주세요.",
                    failure
            );
        }
    }
}
