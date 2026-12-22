package com.project.rampway.plates.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.dto.RecognitionCorrection;
import com.project.rampway.plates.admin.dto.RecognitionInput;
import com.project.rampway.plates.repository.PlateLogRepository;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 담당 기항지의 번호판 인식 결과를 조회·수신하고
// 수동 보정과 예약 매칭 권한을 검사한다.
@Service
@Transactional(readOnly = true)
public class PlateLogService {

    private final AdminScopeService scopes;
    private final PlateRecognitionService logs;
    private final PlateLogRepository repository;

    public PlateLogService(
            AdminScopeService scopes,
            PlateRecognitionService logs,
            PlateLogRepository repository
    ) {
        this.scopes = scopes;
        this.logs = logs;
        this.repository = repository;
    }

    public record Crop(byte[] bytes, String contentType) {}

    // 기존 번호판 인식 세션을 조회한다.
    public Optional<Map<String, Object>> existingSession(
            long actor,
            long stop,
            String session,
            String camera
    ) {
        scopes.requireStop(actor, stop, true);

        return repository.findByRecognitionSessionId(session)
                .map(log -> {
                    if (log.getVoyageStopId() != stop
                            || !camera.equals(log.getCameraId())) {
                        throw new AdminRequestException(
                                HttpStatus.CONFLICT,
                                "RECOGNITION_SESSION_CONFLICT",
                                "저장된 인식 결과의 기항지 또는 카메라가 일치하지 않습니다."
                        );
                    }

                    return detail(actor, log.getId());
                });
    }

    // 기존 인식 기록에 번호판 이미지를 저장한다.
    @Transactional
    public Map<String, Object> attachCrop(
            long actor,
            long stop,
            String session,
            String camera,
            byte[] crop
    ) {
        scopes.requireStop(actor, stop, true);

        var log = repository.findByRecognitionSessionId(session)
                .orElseThrow(() -> new AdminRequestException(
                        HttpStatus.NOT_FOUND,
                        "RECOGNITION_NOT_FOUND",
                        "인식 기록을 찾을 수 없습니다."
                ));

        if (log.getVoyageStopId() != stop) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT,
                    "RECOGNITION_SESSION_CONFLICT",
                    "기항지가 일치하지 않습니다."
            );
        }

        boolean differentCamera =
                log.getCameraId() != null
                        && !log.getCameraId().equals(camera);

        boolean differentCrop =
                crop != null
                        && crop.length > 0
                        && log.getPlateCrop() != null
                        && !Arrays.equals(log.getPlateCrop(), crop);

        if (differentCamera || differentCrop) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT,
                    "RECOGNITION_SESSION_CONFLICT",
                    "동일 세션의 카메라 또는 이미지가 다릅니다."
            );
        }

        log.setCameraId(camera);

        if (crop != null && crop.length > 0) {
            log.setPlateCrop(crop);
            log.setPlateCropContentType("image/jpeg");
        }

        return detail(actor, log.getId());
    }

    // 저장된 번호판 이미지를 조회한다.
    public Crop crop(long actor, long id) {
        scopes.requireStop(actor, logs.stop(id), false);

        var log = repository.findById(id)
                .orElseThrow(() -> new AdminRequestException(
                        HttpStatus.NOT_FOUND,
                        "PLATE_IMAGE_NOT_FOUND",
                        "번호판 이미지가 없습니다."
                ));

        if (log.getPlateCrop() == null
                || log.getPlateCrop().length == 0) {
            throw new AdminRequestException(
                    HttpStatus.NOT_FOUND,
                    "PLATE_IMAGE_NOT_FOUND",
                    "번호판 이미지가 없습니다."
            );
        }

        String mime =
                "image/png".equals(log.getPlateCropContentType())
                        ? "image/png"
                        : "image/jpeg";

        return new Crop(log.getPlateCrop(), mime);
    }

    // 담당 기항지의 인식 로그를 상태·번호판 조건으로 조회한다.
    public AdminPage<Map<String, Object>> list(
            long actor,
            long stop,
            String status,
            String plate,
            String recognitionType,
            int page,
            int size
    ) {
        scopes.requireStop(actor, stop, false);

        return logs.list(
                stop,
                status,
                plate,
                recognitionType,
                page,
                size
        );
    }

    // 성공·재시도·재촬영·수동 검토·미매칭 건수를 집계한다.
    public Map<String, Object> counts(
            long actor,
            long stop
    ) {
        scopes.requireStop(actor, stop, false);

        return logs.counts(stop);
    }

    // 인식 상세 정보·예약 후보·재촬영 안내를 반환한다.
    public Map<String, Object> detail(
            long actor,
            long id
    ) {
        scopes.requireStop(actor, logs.stop(id), false);

        var result = logs.detail(id);

        result.put(
                "reservationMatches",
                logs.candidates(id).get("vehicles")
        );

        result.put(
                "guidance",
                "RECAPTURE_REQUIRED".equals(result.get("status"))
                        && result.get("correctedAt") == null
                        ? "번호판이 선명하게 보이도록 다시 촬영해 주세요."
                        : ""
        );

        return result;
    }

    // 번호판과 상세 JSON을 검사하여 인식 결과를 수신한다.
    @Transactional
    public Map<String, Object> receive(
            long actor,
            RecognitionInput input
    ) {
        scopes.requireStop(
                actor,
                input.voyageStopId(),
                false
        );

        if ("SUCCESS".equals(input.status())
                && (input.plateNumber() == null
                || input.plateNumber().isBlank())) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "PLATE_REQUIRED",
                    "인식 성공 결과에는 차량번호가 필요합니다."
            );
        }

        if ((input.qualityDetails() != null
                && !input.qualityDetails().isObject())
                || (input.retryDetails() != null
                && !input.retryDetails().isObject())) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_RECOGNITION_DETAILS",
                    "인식 상세는 JSON 객체로 입력해 주세요."
            );
        }

        return detail(actor, logs.insert(input));
    }

    // 인식 원본을 보존한 채 번호판과 수정 사유를 기록하고
    // 기존 예약 매칭을 해제한다.
    @Transactional
    public Map<String, Object> correct(
            long actor,
            long id,
            RecognitionCorrection input
    ) {
        scopes.requireStop(actor, logs.stop(id), true);

        logs.lock(id);

        String plate = input.plateNumber() == null
                ? ""
                : input.plateNumber().strip();

        String reason = input.reason() == null
                ? ""
                : input.reason().strip();

        logs.correct(id, actor, plate, reason);

        return detail(actor, id);
    }

    // 같은 운항·기항지의 유효 예약 차량을 수동 매칭한다.
    @Transactional
    public Map<String, Object> match(
            long actor,
            long id,
            long vehicle
    ) {
        scopes.requireStop(actor, logs.stop(id), true);

        logs.lock(id);

        if (!logs.match(id, vehicle, actor)) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT,
                    "RESERVATION_MATCH_FAILED",
                    "현재 기항지의 예약 차량과 번호판을 확인해 주세요."
            );
        }

        return detail(actor, id);
    }
}