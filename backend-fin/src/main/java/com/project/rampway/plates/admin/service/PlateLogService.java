package com.project.rampway.plates.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.dto.RecognitionCorrection;
import com.project.rampway.plates.admin.dto.RecognitionInput;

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

    public PlateLogService(AdminScopeService scopes, PlateRecognitionService logs) {
        this.scopes = scopes;
        this.logs = logs;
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
