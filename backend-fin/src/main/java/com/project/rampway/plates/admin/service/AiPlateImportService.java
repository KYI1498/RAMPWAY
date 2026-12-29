package com.project.rampway.plates.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.dto.AiPlateImport;
import com.project.rampway.plates.admin.dto.RecognitionInput;
import com.project.rampway.security.AdminRole;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// AI가 보관한 최종 결과만 읽어 운영자가 선택한 기항지에 등록한다.
@Service
public class AiPlateImportService {

    private static final int MAX_BASE64_LENGTH = 2_800_000;

    private final RestClient client;
    private final String baseUrl;
    private final AdminScopeService scopes;
    private final PlateLogService logs;
    private final ObjectMapper mapper;
    private final String cameraId;
    private final String internalKey;

    public AiPlateImportService(
            @Value("${rampway.ai.base-url:http://127.0.0.1:8001}") String baseUrl,
            @Value("${rampway.ai.camera-id:1}") String cameraId,
            @Value("${rampway.ai.internal-key:${AI_INTERNAL_KEY:}}") String internalKey,
            AdminScopeService scopes,
            PlateLogService logs,
            ObjectMapper mapper
    ) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));

        this.client = RestClient.builder().requestFactory(factory).build();
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.scopes = scopes;
        this.logs = logs;
        this.mapper = mapper;
        this.cameraId = cameraId;
        this.internalKey = internalKey;
    }

    // 담당 기항지 권한을 확인한 후 서버에 설정된 카메라의 현재 크롭만 전달한다.
    public byte[] liveCrop(long actor, long stop, String requestedCamera, long track) {
        validateCropRequest(actor, stop, requestedCamera);
        if (track < 0) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CAMERA", "설정된 카메라를 확인해 주세요.");
        }
        try {
            return client.get()
                    .uri(baseUrl + "/api/cameras/{cameraId}/tracks/{track}/crop", requestedCamera, track)
                    .header("Authorization", "Bearer " + internalKey)
                    .retrieve()
                    .body(byte[].class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new AdminRequestException(HttpStatus.NOT_FOUND, "PLATE_IMAGE_NOT_FOUND", "현재 번호판 이미지가 없습니다.");
        } catch (RestClientException failure) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "AI_CROP_UNAVAILABLE", "AI 번호판 이미지를 불러올 수 없습니다.");
        }
    }

    // 최근 AI 세션의 크롭도 서버 인증을 통해서만 조회한다.
    public byte[] sessionCrop(long actor, long stop, String requestedCamera, String session) {
        validateCropRequest(actor, stop, requestedCamera);
        if (session == null || !session.matches("[a-zA-Z0-9_-]{1,80}")) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CAMERA", "카메라 또는 세션을 확인해 주세요.");
        }
        try {
            return client.get()
                    .uri(baseUrl + "/api/cameras/{cameraId}/results/{session}/crop", requestedCamera, session)
                    .header("Authorization", "Bearer " + internalKey)
                    .retrieve()
                    .body(byte[].class);
        } catch (HttpClientErrorException.NotFound missing) {
            throw new AdminRequestException(HttpStatus.NOT_FOUND, "PLATE_IMAGE_NOT_FOUND", "번호판 이미지가 만료되었거나 없습니다.");
        } catch (RestClientException failure) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "AI_CROP_UNAVAILABLE", "AI 번호판 이미지를 불러올 수 없습니다.");
        }
    }

    private static final Map<String, String> CAMERA_BY_TYPE = Map.of(
            "ENTRY", "0",
            "LOADING", "1",
            "UNLOADING", "2"
    );

    private String resolveCameraId(String recognitionType) {
        if (recognitionType == null) return cameraId;
        return CAMERA_BY_TYPE.getOrDefault(recognitionType, cameraId);
    }

    @Transactional
    public Map<String, Object> importResult(long actor, AiPlateImport input) {
        scopes.requireStop(actor, input.voyageStopId(), true);

        String targetCameraId = resolveCameraId(input.recognitionType());
        var existing = logs.existingSession(actor, input.voyageStopId(), input.sessionId(), targetCameraId);
        if (existing.isPresent()) {
            var result = existing.get();
            Object type = result.get("recognitionType");
            String recognitionType = type instanceof JsonNode node ? node.asText() : String.valueOf(type);
            if (!input.recognitionType().equals(recognitionType)) {
                throw new AdminRequestException(
                        HttpStatus.CONFLICT,
                        "RECOGNITION_TYPE_CONFLICT",
                        "인식 기록의 승하선 구분이 일치하지 않습니다."
                );
            }
            return result;
        }

        JsonNode snapshot = fetchCameraSnapshot(targetCameraId);
        validateSnapshot(snapshot, targetCameraId);

        for (JsonNode result : snapshot.path("results")) {
            String session = result.path("session_id").asText(result.path("sessionId").asText(""));
            if (!input.sessionId().equals(session)) continue;

            // AI가 공유 DB에 직접 기록하는 구조이므로 백엔드 DB에 없는 세션은 임의로 생성하지 않는다.
            if (result.has("session_id")) {
                throw new AdminRequestException(
                        HttpStatus.CONFLICT,
                        "AI_RESULT_NOT_PERSISTED",
                        "AI 결과가 아직 저장되지 않았거나 연결된 DB가 다릅니다."
                );
            }

            String plate = result.path("plate").asText("");
            String status = resolveStatus(result.path("status").asText(""), plate);
            var details = mapper.createObjectNode();
            details.set("original", result.path("original"));
            details.set("retry", result.path("retry"));
            details.set("reasons", result.path("reasons"));
            details.set("retryErrors", result.path("retry_errors"));

            var recognition = new RecognitionInput(
                    input.sessionId(),
                    input.voyageStopId(),
                    input.recognitionType(),
                    plate.isBlank() ? null : plate,
                    null,
                    result.path("confidence").isNumber() ? (float) result.path("confidence").asDouble() : null,
                    status,
                    Math.max(0, result.path("retries").asInt(0)),
                    null,
                    null,
                    details
            );

            byte[] crop = decodeJpegCrop(result);
            logs.receive(actor, recognition);
            return logs.attachCrop(actor, input.voyageStopId(), input.sessionId(), targetCameraId, crop);
        }

        throw new AdminRequestException(HttpStatus.NOT_FOUND, "AI_RESULT_EXPIRED", "AI 결과가 만료되었습니다. 다시 인식해 주세요.");
    }

    private void validateCropRequest(long actor, long stop, String requestedCamera) {
        scopes.requireStop(actor, stop, false);
        if ("0".equals(requestedCamera)) scopes.requireStop(actor, stop, true);
        if ("2".equals(requestedCamera) && scopes.role(actor) == AdminRole.FIELD_MANAGER) {
            throw AdminScopeService.forbidden();
        }
        boolean allowedCamera = cameraId.equals(requestedCamera)
                || "0".equals(requestedCamera)
                || "2".equals(requestedCamera);
        if (!allowedCamera) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CAMERA", "설정된 카메라를 확인해 주세요.");
        }
        if (internalKey == null || internalKey.isBlank()) {
            throw new AdminRequestException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "AI_CROP_NOT_CONFIGURED",
                    "AI 크롭 서버 인증이 설정되지 않았습니다."
            );
        }
    }

    private JsonNode fetchCameraSnapshot(String targetCameraId) {
        try {
            return client.get()
                    .uri(baseUrl + "/api/cameras/{cameraId}/results", targetCameraId)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientException failure) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "AI_CAMERA_UNAVAILABLE",
                    "AI 카메라 결과에 연결할 수 없습니다."
            );
        }
    }

    private void validateSnapshot(JsonNode snapshot, String expectedCameraId) {
        if (snapshot == null || !snapshot.path("results").isArray()) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "INVALID_AI_CAMERA_RESPONSE",
                    "AI 카메라 응답 형식이 올바르지 않습니다."
            );
        }
        if (!expectedCameraId.equals(snapshot.path("cameraId").asText(""))) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "INVALID_AI_CAMERA_RESPONSE",
                    "요청한 카메라와 AI 응답의 카메라가 다릅니다."
            );
        }
    }

    private static String resolveStatus(String rawStatus, String plate) {
        if ("confirmed".equals(rawStatus)) {
            return plate.isBlank() ? "NO_PLATE" : "SUCCESS";
        }
        return plate.isBlank() ? "NO_PLATE" : "MANUAL_REVIEW";
    }

    private static byte[] decodeJpegCrop(JsonNode result) {
        String encoded = result.path("plateCropBase64").asText("");
        if (encoded.isEmpty()) return null;
        try {
            if (!"image/jpeg".equals(result.path("plateCropContentType").asText("image/jpeg"))) {
                throw new IllegalArgumentException();
            }
            if (encoded.length() > MAX_BASE64_LENGTH) {
                throw new IllegalArgumentException();
            }
            byte[] crop = Base64.getDecoder().decode(encoded);
            if (crop.length < 3 || crop[0] != (byte) 0xff || crop[1] != (byte) 0xd8) {
                throw new IllegalArgumentException();
            }
            return crop;
        } catch (IllegalArgumentException invalid) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLATE_CROP", "번호판 JPEG 응답이 올바르지 않습니다.");
        }
    }
}