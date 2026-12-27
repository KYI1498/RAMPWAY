package com.project.rampway.placement.admin.service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** 가상 배치 검증과 실제 운항 승인의 의미를 분리한다. */
final class PlacementValidationPolicy {
    private PlacementValidationPolicy() {}

    static boolean isVirtualPreview(String mode, JsonNode input) {
        JsonNode decks = input.path("decks");
        if (!"VIRTUAL".equals(mode) || !decks.isArray() || decks.isEmpty()) return false;
        for (JsonNode deck : decks) {
            if (!deck.path("layoutData").path("virtual_deck").asBoolean(false)) return false;
        }
        return true;
    }

    static void applyVirtualResult(ObjectNode result) {
        // 엔진의 좌표·경로 검증 결과만 표시하고 물리 검증은 미확인으로 유지한다.
        result.put("validationScope", "VIRTUAL_DECK_ONLY");
        result.put("virtualValidationPassed", result.path("valid").asBoolean(false));
        result.put("safe", false);
        result.put("physicalRampStatus", "UNVERIFIED");
        result.put("animationEligible", false);
        if (result.path("valid").asBoolean(false)) {
            result.remove("reason");
        }
    }

    // 예외 승인도 엔진의 좌표·경로 검증을 통과한 경우에만 허용한다.
    static boolean canApprove(boolean engineValid, boolean physicalVerified, boolean allowUnverified) {
        return engineValid && (physicalVerified || allowUnverified);
    }
}
