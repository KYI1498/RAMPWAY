package com.project.rampway.plates.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.dto.RecognitionCorrection;
import com.project.rampway.plates.admin.dto.RecognitionInput;
import com.project.rampway.plates.repository.PlateLogRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

// 담당 기항지의 번호판 인식 결과를 조회·수신하고 수동 보정과 예약 매칭 권한을 검사한다.
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class PlateLogService {
    private final AdminScopeService scopes;
    private final PlateRecognitionService logs;
    private final PlateLogRepository repository;

    public PlateLogService(AdminScopeService scopes, PlateRecognitionService logs, PlateLogRepository repository) {
        this.scopes = scopes;
        this.logs = logs;
        this.repository = repository;
    }

    public record Crop(byte[] bytes, String contentType) {}

    public java.util.Optional<Map<String, Object>> existingSession(
            long actor, long stop, String session, String camera) {
        scopes.requireStop(actor, stop, true);
        var existing = repository.findByRecognitionSessionId(session);
        if (existing.isEmpty()) return java.util.Optional.empty();
        var log = existing.get();
        if (log.getVoyageStopId() != stop || !camera.equals(log.getCameraId())) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "RECOGNITION_SESSION_CONFLICT",
                    "저장된 인식 결과의 기항지 또는 카메라가 일치하지 않습니다.");
        }
        return java.util.Optional.of(detail(actor, log.getId()));
    }

    @Transactional
    public Map<String, Object> attachCrop(long actor, long stop, String session, String camera, byte[] crop) {
        scopes.requireStop(actor, stop, true);
        var log = repository.findByRecognitionSessionId(session).orElseThrow();
        if (log.getVoyageStopId() != stop) throw new AdminRequestException(
                HttpStatus.CONFLICT, "RECOGNITION_SESSION_CONFLICT", "기항지가 일치하지 않습니다.");
        // 같은 세션을 다른 카메라나 다른 이미지로 덮어쓰지 않는다.
        if ((log.getCameraId() != null && !log.getCameraId().equals(camera))
                || (log.getCameraCode() != null && !log.getCameraCode().equals(camera))
                || (crop != null && log.getPlateCrop() != null
                    && !java.util.Arrays.equals(log.getPlateCrop(), crop))) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "RECOGNITION_SESSION_CONFLICT",
                    "동일 세션의 카메라 또는 이미지가 다릅니다.");
        }
        log.setCameraId(camera);
        // 기존 camera_code를 보존하고 이행 기간에 동일 식별자를 기록한다.
        log.setCameraCode(camera);
        if (crop != null && crop.length > 0) {
            log.setPlateCrop(crop);
            log.setPlateCropContentType("image/jpeg");
        }
        return detail(actor, log.getId());
    }

    public Crop crop(long actor, long id) {
        scopes.requireStop(actor, logs.stop(id), false);
        var log = repository.findById(id).orElseThrow();
        if (log.getPlateCrop() == null || log.getPlateCrop().length == 0) {
            throw new AdminRequestException(HttpStatus.NOT_FOUND, "PLATE_IMAGE_NOT_FOUND", "번호판 이미지가 없습니다.");
        }
        String mime = "image/png".equals(log.getPlateCropContentType()) ? "image/png" : "image/jpeg";
        return new Crop(log.getPlateCrop(), mime);
    }

    // 담당 기항지의 인식 로그를 상태·번호판 조건으로 조회한다.
    public AdminPage<Map<String, Object>> list(
            long actor, long stop, String status, String plate, int page, int size) {
        scopes.requireStop(actor, stop, false);
        return logs.list(stop, status, plate, page, size);
    }

    // 담당 기항지의 성공·재시도·재촬영·수동 검토·미매칭 건수를 집계한다.
    public Map<String, Object> counts(long actor, long stop) {
        scopes.requireStop(actor, stop, false);
        return logs.counts(stop);
    }

    // 담당 범위를 확인해 인식 상세·예약 후보·재촬영 안내를 반환한다.
    public Map<String, Object> detail(long actor, long id) {
        scopes.requireStop(actor, logs.stop(id), false);
        var result = logs.detail(id);
        result.put("reservationMatches", logs.candidates(id).get("vehicles"));
        result.put(
                "guidance",
                "RECAPTURE_REQUIRED".equals(result.get("status"))
                                && result.get("correctedAt") == null
                        ? "번호판이 선명하게 보이도록 다시 촬영해 주세요."
                        : "");
        return result;
    }

    // 인식 성공 시 번호판과 상세 JSON을 검사하여 결과를 수신한다.
    // 같은 세션에 다른 결과가 오면 충돌 처리한다.
    @Transactional
    public Map<String, Object> receive(long actor, RecognitionInput input) {
        scopes.requireStop(actor, input.voyageStopId(), false);
        if ("SUCCESS".equals(input.status())
                && (input.plateNumber() == null || input.plateNumber().isBlank())) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "PLATE_REQUIRED", "인식 성공 결과에는 차량번호가 필요합니다.");
        }
        if ((input.qualityDetails() != null && !input.qualityDetails().isObject())
                || (input.retryDetails() != null && !input.retryDetails().isObject())) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_RECOGNITION_DETAILS",
                    "인식 상세는 JSON 객체로 입력해 주세요.");
        }
        return detail(actor, logs.insert(input));
    }

    // 현장 관리자가 인식 원본을 보존한 채 번호판·수정 사유를 기록하고 기존 매칭을 해제한다.
    @Transactional
    public Map<String, Object> correct(long actor, long id, RecognitionCorrection input) {
        scopes.requireStop(actor, logs.stop(id), true);
        logs.lock(id);
        logs.correct(id, actor, input.plateNumber().strip(), input.reason().strip());
        return detail(actor, id);
    }

    // 현장 관리자가 같은 운항·기항지의 유효 예약 차량을 번호판으로 수동 매칭한다.
    @Transactional
    public Map<String, Object> match(long actor, long id, long vehicle) {
        scopes.requireStop(actor, logs.stop(id), true);
        logs.lock(id);
        if (!logs.match(id, vehicle, actor)) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT,
                    "RESERVATION_MATCH_FAILED",
                    "현재 기항지의 예약 차량과 번호판을 확인해 주세요.");
        }
        return detail(actor, id);
    }
}
