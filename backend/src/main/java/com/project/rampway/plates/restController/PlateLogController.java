package com.project.rampway.plates.restController;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.plates.dto.AiPlateImport;
import com.project.rampway.plates.dto.RecognitionCorrection;
import com.project.rampway.plates.dto.RecognitionInput;
import com.project.rampway.plates.service.PlateLogService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

// 번호판 인식 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/plate-logs")
public class PlateLogController {
    private final PlateLogService logs;
    private final com.project.rampway.plates.service.PlateReservationLookup reservationLookup;
    private final com.project.rampway.plates.service.AiPlateImportService ai;

    public PlateLogController(PlateLogService logs,
            com.project.rampway.plates.service.PlateReservationLookup reservationLookup,
            com.project.rampway.plates.service.AiPlateImportService ai) {
        this.logs = logs;
        this.reservationLookup = reservationLookup;
        this.ai = ai;
    }

    @PostMapping("/ai-import")
    public ResponseEntity<Map<String, Object>> importResult(
            @Valid @RequestBody AiPlateImport input, Principal actor) {
        return ResponseEntity.ok(ai.importResult(Long.parseLong(actor.getName()), input));
    }

    @GetMapping("/reservation-lookup")
    public ResponseEntity<?> reservationLookup(@RequestParam @Positive long voyageStopId,
            @RequestParam @Size(max = 30) String plate,
            @RequestParam(defaultValue = "false") boolean entryOnly, Principal actor) {
        return noStore(reservationLookup.find(
                Long.parseLong(actor.getName()), voyageStopId, plate, entryOnly));
    }

    @GetMapping("/incheon-context")
    public ResponseEntity<?> incheonContext(Principal actor) {
        return noStore(reservationLookup.incheonContext(Long.parseLong(actor.getName())));
    }

    @GetMapping("/incheon-voyages")
    public ResponseEntity<?> incheonVoyages(
            @RequestParam java.time.LocalDate date, Principal actor) {
        return noStore(reservationLookup.incheonVoyages(Long.parseLong(actor.getName()), date));
    }

    @GetMapping("/live-crop/{track}")
    public ResponseEntity<byte[]> liveCrop(@PathVariable @Min(0) long track,
            @RequestParam @Positive long voyageStopId, @RequestParam @Size(max = 40) String cameraId,
            Principal actor) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.IMAGE_JPEG)
                .body(ai.liveCrop(Long.parseLong(actor.getName()), voyageStopId, cameraId, track));
    }

    @GetMapping("/session-crop/{session}")
    public ResponseEntity<byte[]> sessionCrop(@PathVariable @Size(max = 80) String session,
            @RequestParam @Positive long voyageStopId, @RequestParam @Size(max = 40) String cameraId,
            Principal actor) {
        return ResponseEntity.ok().header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.IMAGE_JPEG)
                .body(ai.sessionCrop(Long.parseLong(actor.getName()), voyageStopId, cameraId, session));
    }

    // 담당 기항지의 인식 로그를 상태·번호판 조건으로 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<Map<String, Object>>> list(
            @RequestParam @Positive long voyageStopId,
            @RequestParam(required = false)
                    @Pattern(regexp = "SUCCESS|NO_PLATE|RECAPTURE_REQUIRED|MANUAL_REVIEW|ERROR")
                    String status,
            @RequestParam(defaultValue = "") @Size(max = 30) String plateNumber,
            @RequestParam(required = false) @Pattern(regexp = "ENTRY|LOADING|UNLOADING|YARD_ENTRY|YARD_EXIT|REENTRY")
                    String recognitionType,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            Principal actor) {
        return noStore(
                logs.list(
                        Long.parseLong(actor.getName()),
                        voyageStopId,
                        status,
                        plateNumber,
                        recognitionType,
                        page,
                        size));
    }

    // 담당 기항지의 성공·재시도·재촬영·수동 검토·미매칭 건수를 집계한다.
    @GetMapping("/summary")
    public ResponseEntity<Map<String, Object>> summary(
            @RequestParam @Positive long voyageStopId, Principal actor) {
        return noStore(logs.counts(Long.parseLong(actor.getName()), voyageStopId));
    }

    // 담당 범위를 확인해 인식 상세·예약 후보·재촬영 안내를 반환한다.
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(
            @PathVariable @Positive long id, Principal actor) {
        return noStore(logs.detail(Long.parseLong(actor.getName()), id));
    }

    @GetMapping("/{id}/crop")
    public ResponseEntity<byte[]> crop(@PathVariable @Positive long id, Principal actor) {
        var image = logs.crop(Long.parseLong(actor.getName()), id);
        return ResponseEntity.ok()
                .header("Cache-Control", "no-store")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(org.springframework.http.MediaType.parseMediaType(image.contentType()))
                .body(image.bytes());
    }

    // 인식 성공 시 번호판과 상세 JSON을 검사하여 결과를 수신한다.
    // 같은 세션에 다른 결과가 오면 충돌 처리한다.
    @PostMapping
    public ResponseEntity<Map<String, Object>> receive(
            @Valid @RequestBody RecognitionInput input, Principal actor) {
        return ResponseEntity.status(201)
                .body(logs.receive(Long.parseLong(actor.getName()), input));
    }

    // 현장 관리자가 인식 원본을 보존한 채 번호판·수정 사유를 기록하고 기존 매칭을 해제한다.
    @PatchMapping("/{id}/correction")
    public ResponseEntity<Map<String, Object>> correct(
            @PathVariable @Positive long id,
            @Valid @RequestBody RecognitionCorrection input,
            Principal actor) {
        return noStore(logs.correct(Long.parseLong(actor.getName()), id, input));
    }

    // 현장 관리자가 같은 운항·기항지의 유효 예약 차량을 번호판으로 수동 매칭한다.
    @PatchMapping("/{id}/match")
    public ResponseEntity<Map<String, Object>> match(
            @PathVariable @Positive long id,
            @RequestParam @Positive long reservationVehicleId,
            Principal actor) {
        return noStore(logs.match(Long.parseLong(actor.getName()), id, reservationVehicleId));
    }
}
