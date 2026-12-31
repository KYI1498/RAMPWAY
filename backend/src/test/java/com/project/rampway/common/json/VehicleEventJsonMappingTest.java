package com.project.rampway.common.json;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.hibernate.type.format.jackson.JacksonJsonFormatMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VehicleEventJsonMappingTest {
    @Test
    void vehicleEventDetailsAndPositionRemainJsonObjects() throws Exception {
        // 차량 이벤트와 실제 위치는 JSON 문자열이 아닌 객체로 저장되어야 한다.
        var json = new ObjectMapper();
        var mapper = new JacksonJsonFormatMapper();
        var details = json.createObjectNode().put("previousStatus", "CHECKED_IN").put("status", "LOADED");
        var position = json.createObjectNode().put("deckId", 1).put("xMm", 100).put("yMm", 200);
        for (var value : new JsonNode[] {details, position}) {
            String stored = mapper.toString(value, JsonNode.class);
            assertTrue(json.readTree(stored).isObject());
            assertEquals(value, mapper.fromString(stored, JsonNode.class));
        }
    }
}
