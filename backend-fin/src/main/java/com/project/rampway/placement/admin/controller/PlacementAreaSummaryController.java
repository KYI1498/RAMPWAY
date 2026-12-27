package com.project.rampway.placement.admin.controller;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.service.ReservationSpacePolicy;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@com.project.rampway.common.web.AdminEndpoint
@RestController
public class PlacementAreaSummaryController {
    private final AdminScopeService scope;
    private final ReservationSpacePolicy policy;

    public PlacementAreaSummaryController(AdminScopeService scope, ReservationSpacePolicy policy) {
        this.scope = scope;
        this.policy = policy;
    }

    @GetMapping("/api/placement-plans/area-summary")
    public ResponseEntity<com.project.rampway.placement.admin.dto.PlacementDtos.AreaSummary> summary(
            @RequestParam long voyageStopId, Principal actor) {
        scope.requireStop(Long.parseLong(actor.getName()), voyageStopId, false);
        var result = policy.areaSummary(voyageStopId);
        return result == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(result);
    }
}
