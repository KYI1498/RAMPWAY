package com.project.rampway.placement.gateway;

import com.project.rampway.access.service.AdminRequestException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

import java.time.Duration;

/** 배치 엔진에 추천과 검증을 요청하고 연동 오류를 API 오류로 변환합니다. **/
@Component
public class PlacementEngine {
    private final RestClient client;
    private final String baseUrl;
    private final String token;

    PlacementEngine(@Value("${rampway.placement.engine-url:}") String baseUrl,
                    @Value("${rampway.placement.engine-token:}") String token) {
        this.baseUrl = baseUrl;
        this.token = token;
        var requests = new SimpleClientHttpRequestFactory();
        requests.setConnectTimeout(Duration.ofSeconds(2));
        requests.setReadTimeout(Duration.ofSeconds(8));
        this.client = RestClient.builder().requestFactory(requests).build();
    }

    public JsonNode request(String operation, JsonNode input) {
        if (baseUrl.isBlank()) {
            throw new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE, "PLACEMENT_ENGINE_UNCONFIGURED",
                    "The placement engine is not configured.");
        }
        try {
            var request = client.post().uri(baseUrl.replaceAll("/+$", "") + "/api/ai/placement/" + operation)
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON);
            if (!token.isBlank()) {
                request.headers(headers -> headers.setBearerAuth(token));
            }
            JsonNode result = request.body(input).retrieve().body(JsonNode.class);
            if (result != null && result.isObject()) {
                return result;
            }
        } catch (RestClientException failure) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "PLACEMENT_ENGINE_FAILED",
                    "The placement engine did not return a usable response.");
        }
        throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE", "Expected a JSON object.");
    }
}
