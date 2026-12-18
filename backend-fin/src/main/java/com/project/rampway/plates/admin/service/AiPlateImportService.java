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

    public AiPlateImportService(
            @Value("${rampway.ai.base-url:http://127.0.0.1:8001}") String baseUrl,
            AdminScopeService scopes, PlateLogService logs, ObjectMapper mapper) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(2));
        factory.setReadTimeout(Duration.ofSeconds(5));
        this.client = RestClient.builder().requestFactory(factory).build();
        this.baseUrl = baseUrl.replaceAll("/+$", "");
        this.scopes = scopes;
        this.logs = logs;
        this.mapper = mapper;
    }

    public Map<String, Object> importResult(long actor, AiPlateImport input) {
        scopes.requireStop(actor, input.voyageStopId(), true);
        JsonNode snapshot;
        try {
            snapshot = client.get().uri(baseUrl + "/api/cameras/1/results")
                    .retrieve().body(JsonNode.class);
        } catch (RestClientException failure) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "AI_CAMERA_UNAVAILABLE",
                    "AI 카메라 결과에 연결할 수 없습니다.");
        }
        if (snapshot == null || !snapshot.path("results").isArray()) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_AI_CAMERA_RESPONSE",
                    "AI 카메라 응답 형식이 올바르지 않습니다.");
        }
        for (JsonNode result : snapshot.path("results")) {
            if (!input.sessionId().equals(result.path("sessionId").asText(""))) continue;
            String plate = result.path("plate").asText("");
            String status = "confirmed".equals(result.path("status").asText(""))
                    && !plate.isBlank() ? "SUCCESS" : plate.isBlank() ? "NO_PLATE" : "MANUAL_REVIEW";
            var details = mapper.createObjectNode();
            details.set("original", result.path("original"));
            details.set("retry", result.path("retry"));
            details.set("reasons", result.path("reasons"));
            details.set("retryErrors", result.path("retry_errors"));
            var recognition = new RecognitionInput(input.sessionId(), input.voyageStopId(),
                    input.recognitionType(), plate.isBlank() ? null : plate, null,
                    result.path("confidence").isNumber() ? (float) result.path("confidence").asDouble() : null,
                    status, Math.max(0, result.path("retries").asInt(0)), null, null, details);
            return logs.receive(actor, recognition);
        }
        throw new AdminRequestException(HttpStatus.NOT_FOUND, "AI_RESULT_EXPIRED",
                "AI 결과가 만료되었습니다. 다시 인식해 주세요.");
    }
}
