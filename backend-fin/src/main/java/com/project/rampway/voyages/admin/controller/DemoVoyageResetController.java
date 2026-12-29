package com.project.rampway.voyages.admin.controller;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.voyages.admin.service.DemoVoyageResetService;
import jakarta.validation.constraints.Positive;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/voyages/{id}/demo-reset")
public class DemoVoyageResetController {
    private final DemoVoyageResetService reset;

    public DemoVoyageResetController(DemoVoyageResetService reset) {
        this.reset = reset;
    }

    @GetMapping
    public Availability availability(@PathVariable @Positive long id, Principal actor) {
        return new Availability(reset.available(Long.parseLong(actor.getName()), id));
    }

    @PostMapping
    public Availability reset(@PathVariable @Positive long id, @RequestBody Confirmation request, Principal actor) {
        reset.reset(Long.parseLong(actor.getName()), id, request.confirmation());
        return new Availability(true);
    }

    public record Availability(boolean enabled) {}
    public record Confirmation(String confirmation) {}
}
