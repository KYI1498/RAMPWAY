package com.project.rampway.reservations.controller;

import com.project.rampway.reservations.service.CustomerPlacementPreviewService;
import com.project.rampway.security.SessionPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reservations")
public class CustomerPlacementPreviewController {
    private final CustomerPlacementPreviewService previews;

    public CustomerPlacementPreviewController(CustomerPlacementPreviewService previews) {
        this.previews = previews;
    }

    @PostMapping("/placement-preview")
    public CustomerPlacementPreviewService.Result preview(@AuthenticationPrincipal SessionPrincipal actor,
            @RequestBody CustomerPlacementPreviewService.Request request) {
        return previews.preview(actor, request);
    }
}
