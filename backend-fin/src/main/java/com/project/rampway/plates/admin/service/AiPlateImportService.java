package com.project.rampway.plates.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.dto.AiPlateImport;
import com.project.rampway.plates.admin.dto.RecognitionInput;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.Map;

// AI가 보관한 최종 결과만 읽어 운영자가 선택한 기항지에 등록한다.
@Service
public class AiPlateImportService {
    private final RestClient client;
    private final String baseUrl;
    private final AdminScopeService scopes;
    private final PlateLogService logs;
    private final ObjectMapper mapper;
    private final String cameraId;

    public AiPlateImportService(
            @Value("${rampway.ai.base-url:http://127.0.0.1:8001}") String baseUrl,
            @Value("${rampway.ai.camera-id:1}") String cameraId,
            AdminScopeService scopes, PlateLogService logs, ObjectMapper mapper) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.scopes = scopes;
        this.logs = logs;
        this.mapper = mapper;
        this.cameraId = cameraId;
    }

    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> importResult(long actor, AiPlateImport input) {
        scopes.requireStop(actor, input.voyageStopId(), true);
        var existing = logs.existingSession(actor, input.voyageStopId(), input.sessionId(), cameraId);
        if (existing.isPresent()) return existing.get();
        JsonNode snapshot;
        try {
            snapshot = client.get().uri(baseUrl + "/api/cameras/{cameraId}/results", cameraId)
                    .retrieve().body(JsonNode.class);
        } catch (RestClientException failure) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "AI_CAMERA_UNAVAILABLE",
                    "AI 카메라 결과에 연결할 수 없습니다.");
        }
        if (snapshot == null || !snapshot.path("results").isArray()) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_AI_CAMERA_RESPONSE",
                    "AI 카메라 응답 형식이 올바르지 않습니다.");
        }
        // 요청한 카메라와 AI가 반환한 카메라가 같은지 확인한다.
        if (!cameraId.equals(snapshot.path("cameraId").asText(""))) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_AI_CAMERA_RESPONSE",
                    "요청한 카메라와 AI 응답의 카메라가 다릅니다.");
        }
        for (JsonNode result : snapshot.path("results")) {
            String session = result.path("session_id").asText(result.path("sessionId").asText(""));
            if (!input.sessionId().equals(session)) continue;
            // Current AI writes to the shared database. Never create a second record
            // when its session is missing from this backend's database.
            if (result.has("session_id")) {
                throw new AdminRequestException(HttpStatus.CONFLICT, "AI_RESULT_NOT_PERSISTED",
                        "AI 결과가 아직 저장되지 않았거나 연결된 DB가 다릅니다.");
            }
            String plate = result.path("plate").asText("");
            String status = "confirmed".equals(result.path("status").asText(""))
                    ? (!plate.isBlank() ? "SUCCESS" : "NO_PLATE")
                    : plate.isBlank() ? "NO_PLATE" : "MANUAL_REVIEW";
            var details = mapper.createObjectNode();
            details.set("original", result.path("original"));
            details.set("retry", result.path("retry"));
            details.set("reasons", result.path("reasons"));
            details.set("retryErrors", result.path("retry_errors"));
            var recognition = new RecognitionInput(input.sessionId(), input.voyageStopId(),
                    input.recognitionType(), plate.isBlank() ? null : plate, null,
                    result.path("confidence").isNumber() ? (float) result.path("confidence").asDouble() : null,
                    status, Math.max(0, result.path("retries").asInt(0)), null, null, details);
            byte[] crop = null;
            String encoded = result.path("plateCropBase64").asText("");
            if (!encoded.isEmpty()) {
                try {
                    if (!"image/jpeg".equals(result.path("plateCropContentType").asText("image/jpeg")))
                        throw new IllegalArgumentException();
                    if (encoded.length() > 2_800_000) throw new IllegalArgumentException();
                    crop = java.util.Base64.getDecoder().decode(encoded);
                    if (crop.length < 3 || crop[0] != (byte) 0xff || crop[1] != (byte) 0xd8)
                        throw new IllegalArgumentException();
                } catch (IllegalArgumentException invalid) {
                    throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLATE_CROP", "번호판 JPEG 응답이 올바르지 않습니다.");
                }
            }
            logs.receive(actor, recognition);
            return logs.attachCrop(actor, input.voyageStopId(), input.sessionId(), cameraId, crop);
        }
        throw new AdminRequestException(HttpStatus.NOT_FOUND, "AI_RESULT_EXPIRED",
                "AI 결과가 만료되었습니다. 다시 인식해 주세요.");
    }
}
