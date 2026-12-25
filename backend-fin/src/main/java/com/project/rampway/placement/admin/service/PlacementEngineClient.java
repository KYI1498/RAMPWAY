package com.project.rampway.placement.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.stowage.v74.V74PlacementAdapter;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import tools.jackson.databind.JsonNode;

import java.time.Duration;

// AI 서버에 배치 추천·검증을 요청하고 통신 실패와 잘못된 응답을 구분한다.
@Component
public class PlacementEngineClient {
    private final RestClient client;
    private final String baseUrl;
    private final String token;
    private final String engineMode;
    private final V74PlacementAdapter v74;

    PlacementEngineClient(
            @Value("${rampway.placement.engine-url:}") String baseUrl,
            @Value("${rampway.placement.engine-token:}") String token,
            @Value("${rampway.placement.engine-mode:external}") String engineMode,
            V74PlacementAdapter v74) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.engineMode = engineMode;
        this.v74 = v74;
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    // 검증한 배치 입력으로 AI 추천·검증 API를 호출하고 응답 형식·통신 오류를 검사한다.
    public JsonNode request(String operation, JsonNode input) {
        if ("v74".equalsIgnoreCase(engineMode)) {
            return v74.request(operation, input);
        }
        if (!"external".equalsIgnoreCase(engineMode)) {
            throw new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE,
                    "PLACEMENT_ENGINE_MODE_UNSUPPORTED", "Supported placement engine modes are external and v74.");
        }
        if (baseUrl.isBlank()) {
            throw new AdminRequestException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PLACEMENT_ENGINE_UNCONFIGURED",
                    "The placement engine is not configured.");
        }
        try {
            var request =
                    client.post()
                            .uri(baseUrl.replaceAll("/+$", "") + "/api/ai/placement/" + operation)
                            .contentType(org.springframework.http.MediaType.APPLICATION_JSON);
            if (!token.isBlank()) {
                request.headers(headers -> headers.setBearerAuth(token));
            }
            JsonNode result = request.body(input).retrieve().body(JsonNode.class);
            if (result != null && result.isObject()) {
                return result;
            }
        } catch (RestClientException failure) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "PLACEMENT_ENGINE_FAILED",
                    "The placement engine did not return a usable response.");
        }
        throw new AdminRequestException(
                HttpStatus.BAD_GATEWAY,
                "INVALID_PLACEMENT_ENGINE_RESPONSE",
                "Expected a JSON object.");
    }

    public JsonNode diagnose(JsonNode input) {
        if (!"v74".equalsIgnoreCase(engineMode))
            throw new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE,
                    "PLACEMENT_DIAGNOSTICS_UNAVAILABLE", "V7.4 엔진 모드에서 진단할 수 있습니다.");
        return v74.diagnose(input);
    }
}
