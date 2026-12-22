package com.project.rampway.plates.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.plates.admin.dto.RecognitionInput;
import com.project.rampway.plates.entity.PlateLog;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.*;

// 인식 세션의 중복 수신을 검사하고 원본·수정 이력을 보존하며 번호판에 맞는 예약 차량을 찾는다.
@Service
public class PlateRecognitionService {
    private final PlateLogRepository logs;
    private final VoyageStopRepository stops;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public PlateRecognitionService(
            PlateLogRepository logs,
            VoyageStopRepository stops,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            JpaJson json,
            ObjectMapper mapper) {
        this.logs = logs;
        this.stops = stops;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.json = json;
        this.mapper = mapper;
    }

    private PlateLog require(long id) {
        return logs.findById(id)
                .orElseThrow(
                        () ->
                                new AdminRequestException(
                                        HttpStatus.NOT_FOUND,
                                        "PLATE_LOG_NOT_FOUND",
                                        "인식 결과를 찾을 수 없습니다."));
    }

    // 인식 로그의 담당 범위 확인에 필요한 기항지 ID를 읽는다.
    public long stop(long id) {
        return require(id).getVoyageStopId();
    }

    // 번호판 수정·매칭 처리가 경합하지 않도록 인식 로그를 잠근다.
    public void lock(long id) {
        logs.findByIdForUpdate(id).orElseThrow();
    }

    // 기존 plate_logs에서 관리자 응답에 정의된 인식 필드만 선택하여 반환한다.
    public Map<String, Object> detail(long id) {
        return detail(require(id));
    }

    private Map<String, Object> detail(PlateLog log) {
        var node = json.view(log);
        Map<String, Object> result = new LinkedHashMap<>();
        for (String field :
                List.of(
                        "id",
                        "voyageId",
                        "voyageStopId",
                        "portId",
                        "recognitionType",
                        "originalPlateNumber",
                        "plateNumber",
                        "correctedPlateNumber",
                        "detectionConfidence",
                        "ocrConfidence",
                        "status",
                        "retryCount",
                        "qualityDetails",
                        "retryDetails",
                        "imagePath",
                        "recognizedAt",
                        "reservationVehicleId",
                        "correctedAt",
                        "correctedBy",
                        "correctionHistory")) {
            result.put(field, node.get(field));
        }
        result.put("sessionId", node.get("recognitionSessionId"));
        result.put("cameraId", log.getCameraId());
        result.put("hasCrop", log.getPlateCrop() != null && log.getPlateCrop().length > 0);
        result.put("errorTypes", log.getErrorTypes());
        result.put("processingTimeMs", log.getProcessingTimeMs());
        result.put("matchedAt", log.getMatchedAt());
        result.put("status", log.getStatus());
        result.put("correctedAt", log.getCorrectedAt());
        return result;
    }

    // 기항지·상태·번호판 검색 조건을 JPA Specification에 반영한다.
    public AdminPage<Map<String, Object>> list(
            long stop, String status, String plate, String recognitionType, int page, int size) {
        Specification<PlateLog> filter =
                (r, q, cb) -> {
                    var predicates = new ArrayList<jakarta.persistence.criteria.Predicate>();
                    predicates.add(cb.equal(r.get("voyageStopId"), stop));
                    if (recognitionType != null) predicates.add(cb.equal(r.get("recognitionType"), recognitionType));
                    if (status != null) predicates.add(cb.equal(r.get("status"), status));
                    if (plate != null && !plate.isBlank()) {
                        String pattern =
                                "%"
                                        + plate.toLowerCase(Locale.ROOT)
                                                .replace("!", "!!")
                                                .replace("%", "!%")
                                                .replace("_", "!_")
                                        + "%";
                        predicates.add(
                                cb.like(
                                        cb.lower(
                                                cb.coalesce(
                                                        r.<String>get("correctedPlateNumber"),
                                                        r.get("plateNumber"))),
                                        pattern,
                                        '!'));
                    }
                    return cb.and(
                            predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
                };
        return AdminPage.from(
                logs.findAll(
                                filter,
                                PageRequest.of(
                                        page,
                                        size,
                                        Sort.by(Sort.Direction.DESC, "recognizedAt", "id")))
                        .map(this::detail));
    }

    // 원본 인식 결과와 수동 보정 여부를 함께 반영하여 모니터링 건수를 계산한다.
    public Map<String, Object> counts(long stop) {
        var all = logs.findByVoyageStopId(stop);
        return Map.of(
                "total",
                all.size(),
                "recognized",
                all.stream()
                        .filter(l -> "SUCCESS".equals(l.getStatus()) || l.getCorrectedAt() != null)
                        .count(),
                "retried",
                all.stream().filter(l -> l.getRetryCount() != null && l.getRetryCount() > 0).count(),
                "recaptureRequired",
                all.stream()
                        .filter(
                                l ->
                                        "RECAPTURE_REQUIRED".equals(l.getStatus())
                                                && l.getCorrectedAt() == null)
                        .count(),
                "manualReview",
                all.stream()
                        .filter(
                                l ->
                                        List.of("NO_PLATE", "MANUAL_REVIEW", "ERROR")
                                                        .contains(l.getStatus())
                                                && l.getCorrectedAt() == null)
                        .count(),
                "unmatched",
                all.stream().filter(l -> l.getReservationVehicleId() == null).count());
    }

    // 동일한 인식 세션 결과는 기존 ID를 반환한다.
    // 새로운 결과에는 기항지의 운항·항구를 연결한다.
    public long insert(RecognitionInput input) {
        var stop = stops.findByIdForUpdate(input.voyageStopId()).orElseThrow();
        // AI가 같은 세션 결과를 재전송하면 원본을 덮어쓰지 않고 기존 입력과 일치하는지 확인한다.
        var existing = logs.findByRecognitionSessionId(input.sessionId());
        if (existing.isPresent()) {
            var l = existing.get();
            boolean same =
                    Objects.equals(l.getVoyageStopId(), input.voyageStopId())
                            && Objects.equals(l.getRecognitionType(), input.recognitionType())
                            && Objects.equals(l.getOriginalPlateNumber(), input.plateNumber())
                            && Objects.equals(l.getStatus(), input.status())
                            && l.getRetryCount().intValue() == input.retryCount()
                            && Objects.equals(
                                    l.getDetectionConfidence(), input.detectionConfidence())
                            && Objects.equals(l.getOcrConfidence(), input.ocrConfidence())
                            && Objects.equals(l.getImagePath(), input.imagePath())
                            && Objects.equals(
                                    l.getQualityDetails(), json.persist(input.qualityDetails()))
                            && Objects.equals(
                                    l.getRetryDetails(), json.persist(input.retryDetails()));
            if (!same)
                throw new AdminRequestException(
                        HttpStatus.CONFLICT,
                        "RECOGNITION_SESSION_CONFLICT",
                        "동일 세션에 다른 결과가 저장되어 있습니다.");
            return l.getId();
        }
        var log = PlateLog.createForAdmin();
        log.setRecognitionSessionId(input.sessionId());
        log.setVoyageStopId(stop.getId());
        log.setVoyageId(stop.getVoyageId());
        log.setPortId(stop.getPortId());
        log.setRecognitionType(input.recognitionType());
        log.setOriginalPlateNumber(input.plateNumber());
        log.setPlateNumber(input.plateNumber());
        log.setStatus(input.status());
        log.setDetectionConfidence(input.detectionConfidence());
        log.setOcrConfidence(input.ocrConfidence());
        log.setRetryCount(input.retryCount());
        log.setImagePath(input.imagePath());
        log.setQualityDetails(json.persist(input.qualityDetails()));
        log.setRetryDetails(json.persist(input.retryDetails()));
        log.setRecognizedAt(Instant.now().truncatedTo(MICROS));
        return logs.saveAndFlush(log).getId();
    }

    // 수정자·사유·시각을 correction_history에 추가하고 기존 매칭 정보를 초기화한다.
    public void correct(long id, long actor, String plate, String reason) {
        var log = require(id);
        var history =
                log.getCorrectionHistory() == null
                        ? mapper.createArrayNode()
                        : (tools.jackson.databind.node.ArrayNode)
                                json.view(log.getCorrectionHistory());
        history.add(
                mapper.createObjectNode()
                        .put("plateNumber", plate)
                        .put("reason", reason)
                        .put("actorId", actor)
                        .put("at", Instant.now().truncatedTo(MICROS).toString()));
        log.setCorrectedPlateNumber(plate);
        log.setCorrectedBy(actor);
        log.setCorrectedAt(Instant.now().truncatedTo(MICROS));
        // 수정된 번호판으로 예약 차량을 다시 선택해야 하므로 이전 번호판으로 연결한 매칭은 해제한다.
        log.setReservationVehicleId(null);
        log.setMatchedAt(null);
        log.setMatchedBy(null);
        log.setCorrectionHistory(json.persist(history));
        logs.save(log);
    }

    private List<ReservationVehicle> matches(PlateLog log) {
        var ids =
                reservations.findByVoyageId(log.getVoyageId()).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED")
                                                .contains(r.getStatus()))
                        .filter(
                                r ->
                                        Objects.equals(r.getBoardingStopId(), log.getVoyageStopId())
                                                || Objects.equals(
                                                        r.getAlightingStopId(),
                                                        log.getVoyageStopId()))
                        .map(r -> r.getId())
                        .collect(java.util.stream.Collectors.toSet());
        String plate =
                normalize(
                        log.getCorrectedPlateNumber() == null
                                ? log.getPlateNumber()
                                : log.getCorrectedPlateNumber());
        return vehicles.findByVoyageId(log.getVoyageId()).stream()
                .filter(v -> ids.contains(v.getReservationId()))
                .filter(
                        v ->
                                !"CANCELLED".equals(v.getStatus())
                                        && !plate.isEmpty()
                                        && plate.equals(normalize(v.getPlateNumber())))
                .toList();
    }

    // 정규화한 번호판으로 유효 예약 차량의 제원·계근 여부를 조회한다.
    public Map<String, Object> candidates(long id) {
        return Map.of(
                "vehicles",
                matches(require(id)).stream()
                        .map(
                                v -> {
                                    var n =
                                            mapper.createObjectNode()
                                                    .put("reservationVehicleId", v.getId())
                                                    .put("plateNumber", v.getPlateNumber());
                                    reservations.findById(v.getReservationId()).ifPresent(r ->
                                            n.put("reservationNumber", r.getReservationNumber())
                                                    .put("boardingStopId", r.getBoardingStopId())
                                                    .put("alightingStopId", r.getAlightingStopId()));
                                    n.put("vehicleType", v.getVehicleType());
                                    n.set("lengthMm", mapper.valueToTree(v.getLengthMm()));
                                    n.set("widthMm", mapper.valueToTree(v.getWidthMm()));
                                    n.set("heightMm", mapper.valueToTree(v.getHeightMm()));
                                    n.set("estimatedWeightKg", mapper.valueToTree(v.getWeightKg()));
                                    n.set(
                                            "actualWeightKg",
                                            mapper.valueToTree(v.getActualWeightKg()));
                                    n.put("weighed", v.getActualWeightKg() != null);
                                    return n;
                                })
                        .toList());
    }

    // 성공·수동 보정 번호판이 예약 차량과 일치할 때만 매칭 관리자·시각을 기록한다.
    public boolean match(long id, long vehicle, long actor) {
        var log = require(id);
        if (!("SUCCESS".equals(log.getStatus()) || log.getCorrectedAt() != null)
                || matches(log).stream().noneMatch(v -> v.getId() == vehicle)) return false;
        log.setReservationVehicleId(vehicle);
        log.setMatchedAt(Instant.now().truncatedTo(MICROS));
        log.setMatchedBy(actor);
        logs.save(log);
        return true;
    }

    private static String normalize(String plate) {
        return plate == null ? "" : plate.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }
}
