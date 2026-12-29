package com.project.rampway.reservations.admin.controller;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.ReservationCancellationService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/reservations/{id}/cancel")
public class OnsiteCancellationController {
    private final ReservationCancellationService cancellations;

    public OnsiteCancellationController(ReservationCancellationService cancellations) {
        this.cancellations = cancellations;
    }

    @PostMapping
    public ReservationDtos.Detail cancel(@AuthenticationPrincipal SessionPrincipal actor, @PathVariable Long id,
            @Valid @RequestBody(required = false) ReservationDtos.Cancel request) {
        return cancellations.cancelOnsite(actor, id, request);
    }
}
