package com.project.rampway.reservations.restController;

import com.project.rampway.reservations.service.ReservationGuidanceService;
import com.project.rampway.security.SessionPrincipal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/reservations/{id}/vehicles/{vehicleId}")
public class ReservationGuidanceController {
    private final ReservationGuidanceService guidance;

    public ReservationGuidanceController(ReservationGuidanceService guidance) {
        this.guidance = guidance;
    }

    @GetMapping("/deck-position")
    public ResponseEntity<ReservationGuidanceService.Deck> deck(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable long id, @PathVariable long vehicleId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.deck(actor, id, vehicleId));
    }

    @GetMapping("/call-status")
    public ResponseEntity<ReservationGuidanceService.CallStatus> call(@AuthenticationPrincipal SessionPrincipal actor,
            @PathVariable long id, @PathVariable long vehicleId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(guidance.call(actor, id, vehicleId));
    }
}
