package com.project.rampway.placement.admin.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class PlacementValidationPolicyTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void virtualApprovalRequiresSuccessfulEngineAndVerifiedVirtualEvents() {
        // 가상 이벤트가 없거나 엔진이 거절한 계획은 승인하지 않는다.
        assertFalse(PlacementValidationPolicy.canApproveVirtualPlan(json.readTree("""
                {"valid":true,"routeProof":{"events":[]}}
                """)));
        assertFalse(PlacementValidationPolicy.canApproveVirtualPlan(json.readTree("""
                {"valid":false,"routeProof":{"events":[{"verified":true}]}}
                """)));
        assertFalse(PlacementValidationPolicy.canApproveVirtualPlan(json.readTree("""
                {"valid":true,"routeProof":{"events":[{"verified":false}]}}
                """)));
        assertTrue(PlacementValidationPolicy.canApproveVirtualPlan(json.readTree("""
                {"valid":true,"physicalRampStatus":"UNVERIFIED",
                 "routeProof":{"events":[{"verified":true}]}}
                """)));
    }

    @Test
    void approvalRequiresEngineSuccessAndPhysicalProofOrExplicitOverride() {
        assertFalse(PlacementValidationPolicy.canApprove(true, false, false));
        assertTrue(PlacementValidationPolicy.canApprove(true, false, true));
        assertFalse(PlacementValidationPolicy.canApprove(false, false, true));
        assertFalse(PlacementValidationPolicy.canApprove(false, true, true));
        assertTrue(PlacementValidationPolicy.canApprove(true, true, false));
    }

    @Test
    void onlyExplicitVirtualDeckPreviewUsesVirtualValidation() {
        var input = json.readTree("""
                {"decks":[{"layoutData":{"virtual_deck":true}}]}
                """);
        assertTrue(PlacementValidationPolicy.isVirtualPreview("VIRTUAL", input));
        assertFalse(PlacementValidationPolicy.isVirtualPreview("FINAL", input));
        assertFalse(PlacementValidationPolicy.isVirtualPreview("VIRTUAL", json.readTree("""
                {"decks":[{"layoutData":{"virtual_deck":false}}]}
                """)));
        assertFalse(PlacementValidationPolicy.isVirtualPreview("VIRTUAL", json.readTree("""
                {"decks":[]}
                """)));
    }

    @Test
    void virtualSuccessDoesNotAuthorizePhysicalOperations() {
        var result = json.createObjectNode().put("valid", true)
                .put("reason", "PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE");
        PlacementValidationPolicy.applyVirtualResult(result);
        assertTrue(result.path("virtualValidationPassed").asBoolean());
        assertFalse(result.path("safe").asBoolean());
        assertFalse(result.path("animationEligible").asBoolean());
        assertEquals("UNVERIFIED", result.path("physicalRampStatus").asString());
        assertFalse(result.has("reason"));
    }

    @Test
    void virtualFailureKeepsEngineReason() {
        var result = json.createObjectNode().put("valid", false).put("reason", "VEHICLE_CLEARANCE");
        PlacementValidationPolicy.applyVirtualResult(result);
        assertFalse(result.path("virtualValidationPassed").asBoolean());
        assertEquals("VEHICLE_CLEARANCE", result.path("reason").asString());
    }
}
