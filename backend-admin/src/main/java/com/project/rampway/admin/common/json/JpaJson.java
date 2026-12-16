package com.project.rampway.admin.common.json;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// JPA 저장용 JSON과 HTTP 응답용 JSON을 변환하고 날짜 표현을 일정하게 유지한다.
@Component
public class JpaJson {
    private final ObjectMapper json;
    private final com.fasterxml.jackson.databind.ObjectMapper persistentJson =
            new com.fasterxml.jackson.databind.ObjectMapper()
                    .findAndRegisterModules()
                    .disable(
                            com.fasterxml.jackson.databind.SerializationFeature
                                    .WRITE_DATES_AS_TIMESTAMPS);

    public JpaJson(ObjectMapper json) {
        this.json = json;
    }

    public JsonNode view(Object value) {
        try {
            return json.readTree(persistentJson.writeValueAsString(value));
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalStateException("응답 데이터를 변환할 수 없습니다.", failure);
        }
    }

    public com.fasterxml.jackson.databind.JsonNode persist(JsonNode value) {
        if (value == null || value.isNull()) return null;
        try {
            return persistentJson.readTree(value.toString());
        } catch (com.fasterxml.jackson.core.JsonProcessingException failure) {
            throw new IllegalArgumentException("JSON 형식을 확인해 주세요.", failure);
        }
    }
}
