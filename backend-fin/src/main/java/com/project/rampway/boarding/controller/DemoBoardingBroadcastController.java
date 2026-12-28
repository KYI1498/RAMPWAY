package com.project.rampway.boarding.controller;

import com.project.rampway.boarding.service.DemoBoardingBroadcastService;
import com.project.rampway.boarding.service.PublicVehicleGuidanceService;
import com.project.rampway.common.web.AdminEndpoint;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.security.Principal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/voyage-stops/{stop}/demo-boarding-calls")
public class DemoBoardingBroadcastController {
    private final DemoBoardingBroadcastService broadcasts;

    public DemoBoardingBroadcastController(DemoBoardingBroadcastService broadcasts) {
        this.broadcasts = broadcasts;
    }

    public record Request(@NotBlank String previewId, @Positive long vehicleId) {}

    @PostMapping
    public ResponseEntity<PublicVehicleGuidanceService.Boarding> publish(@PathVariable long stop,
            @Valid @RequestBody Request request, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(broadcasts.publish(Long.parseLong(actor.getName()), stop, request.previewId(), request.vehicleId()));
    }

    @DeleteMapping
    public ResponseEntity<Void> clear(@PathVariable long stop, Principal actor) {
        broadcasts.clear(Long.parseLong(actor.getName()), stop);
        return ResponseEntity.noContent().build();
    }
}
