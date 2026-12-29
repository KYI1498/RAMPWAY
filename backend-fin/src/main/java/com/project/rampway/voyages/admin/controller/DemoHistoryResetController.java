package com.project.rampway.voyages.admin.controller;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.voyages.admin.service.DemoVoyageResetService;
import jakarta.validation.constraints.Positive;
import java.security.Principal;
import org.springframework.web.bind.annotation.*;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/voyages/{id}/demo-history-reset")
public class DemoHistoryResetController {
    private final DemoVoyageResetService reset;

    public DemoHistoryResetController(DemoVoyageResetService reset) {
        this.reset = reset;
    }

    @GetMapping
    public Availability availability(@PathVariable @Positive long id, @RequestParam @Positive long stopId,
            @RequestParam String kind, Principal actor) {
        return new Availability(reset.historyAvailable(Long.parseLong(actor.getName()), id, stopId, kind));
    }

    @PostMapping
    public Availability reset(@PathVariable @Positive long id, @RequestBody Request request, Principal actor) {
        reset.resetHistory(Long.parseLong(actor.getName()), id, request.stopId(), request.kind(), request.confirmation());
        return new Availability(true);
    }

    public record Availability(boolean enabled) {}
    public record Request(long stopId, String kind, String confirmation) {}
}
