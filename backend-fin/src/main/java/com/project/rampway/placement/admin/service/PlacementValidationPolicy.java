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

    static boolean isDemoVirtualDeck(JsonNode input) {
        JsonNode decks = input.path("decks");
        if (!decks.isArray() || decks.isEmpty()) return false;
        for (JsonNode deck : decks) {
            if (!deck.path("layoutData").path("virtual_deck").asBoolean(false)
                    || !"STERN_40".equals(deck.path("layoutData").path("profile").asString(""))) return false;
        }
        return true;
    }

    static boolean canApproveDemo(boolean authorizedDemo, JsonNode input, JsonNode validation) {
        return authorizedDemo && isDemoVirtualDeck(input)
                && validation.path("valid").asBoolean(false)
                && "VERIFIED".equals(validation.path("virtualPathStatus").asString(""))
                && validation.path("routeProof").isObject()
                && "VERIFIED".equals(validation.path("routeProof").path("virtualPathStatus").asString(""))
                && validation.path("routeProof").path("virtualPlaybackEligible").asBoolean(false)
                && java.util.Set.of("VIRTUAL_DECK_GATE_ONLY", "RETAINED_GEOMETRIC_PATH")
                        .contains(validation.path("routeProof").path("proofScope").asString(""));
    }

    static void applyDemoResult(ObjectNode result) {
        result.put("validationScope", "DEMO_VIRTUAL_DECK_PATHS");
        result.put("virtualValidationPassed", result.path("valid").asBoolean(false));
        result.put("demoApprovalEligible", result.path("valid").asBoolean(false));
        result.put("safe", false);
        result.put("physicalRampStatus", "UNVERIFIED");
        result.put("animationEligible", false);
        if (result.path("valid").asBoolean(false)) result.remove("reason");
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

    // 운영 계획도 엔진이 재검증한 가상 경로가 있을 때만 계획으로 확정한다.
    // 실제 램프 개방 권한은 이 판정으로 부여하지 않는다.
    static boolean canApproveVirtualPlan(JsonNode result) {
        JsonNode events = result.path("routeProof").path("events");
        if (!result.path("valid").asBoolean(false) || !events.isArray() || events.isEmpty()) return false;
        for (JsonNode event : events) {
            if (!event.path("verified").asBoolean(false)) return false;
        }
        return true;
    }

    // 예외 승인도 엔진의 좌표·경로 검증을 통과한 경우에만 허용한다.
    static boolean canApprove(boolean engineValid, boolean physicalVerified, boolean allowUnverified) {
        return engineValid && (physicalVerified || allowUnverified);
    }
}
