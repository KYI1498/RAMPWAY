package com.project.rampway.boarding.controller;

import com.project.rampway.boarding.service.BoardingDecisionListener;
import com.project.rampway.boarding.service.BoardingCallService;
import com.project.rampway.boarding.dto.BoardingCallDto.*;
import com.project.rampway.common.web.AdminEndpoint;
import java.security.Principal;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin")
public class BoardingCallController {
    private final BoardingCallService calls;
    private final BoardingDecisionListener decisions;

    public BoardingCallController(BoardingCallService calls, BoardingDecisionListener decisions) {
        this.calls = calls;
        this.decisions = decisions;
    }

    @GetMapping("/voyage-stops/{stop}/boarding-calls")
    public ResponseEntity<State> current(@PathVariable long stop, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(calls.current(Long.parseLong(actor.getName()), stop));
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{action}")
    public ResponseEntity<State> call(@PathVariable long stop, @PathVariable String action,
            @RequestParam(required = false) Long vehicleId, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(calls.call(Long.parseLong(actor.getName()), stop, action, vehicleId));
    }

    @GetMapping("/boarding-alerts")
    public ResponseEntity<java.util.List<Alert>> alerts(
            @RequestParam(defaultValue = "false") boolean includeActive, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(calls.alerts(Long.parseLong(actor.getName()), includeActive));
    }

    @GetMapping("/voyage-stops/{stop}/boarding-updates")
    public ResponseEntity<java.util.List<Update>> updates(@PathVariable long stop, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(calls.vesselUpdates(Long.parseLong(actor.getName()), stop));
    }

    @GetMapping("/boarding-updates")
    public ResponseEntity<java.util.List<Update>> allUpdates(Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(calls.vesselUpdates(Long.parseLong(actor.getName())));
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{vehicle}/confirm")
    public ResponseEntity<Result> confirm(@PathVariable long stop, @PathVariable long vehicle,
            @RequestParam boolean noShow, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(decisions.decide(Long.parseLong(actor.getName()), stop, vehicle, noShow));
    }
}
