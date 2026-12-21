package com.project.rampway.boarding;

import com.project.rampway.common.web.AdminEndpoint;
import java.security.Principal;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;

@AdminEndpoint
@RestController
@ConditionalOnProperty(name = "rampway.boarding.enabled", havingValue = "true")
@RequestMapping("/api/admin")
public class BoardingCallController {
    private final BoardingCallService calls;
    public BoardingCallController(BoardingCallService calls) { this.calls = calls; }

    @GetMapping("/boarding-stops")
    public Object stops(Principal actor) {
        return calls.boardingStops(Long.parseLong(actor.getName()));
    }

    @GetMapping("/voyage-stops/{stop}/boarding-calls")
    public Object list(@PathVariable long stop, Principal actor) {
        return calls.list(Long.parseLong(actor.getName()), stop);
    }

    @GetMapping("/boarding-notifications")
    public ResponseEntity<?> notifications(Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(calls.notifications(Long.parseLong(actor.getName())));
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls")
    public Object start(@PathVariable long stop, Principal actor) {
        long id = Long.parseLong(actor.getName());
        calls.start(id, stop);
        return calls.list(id, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/board")
    public Object board(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.fieldDecision(member, stop, id, false);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/no-show")
    public Object noShow(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.fieldDecision(member, stop, id, true);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/recall")
    public Object recall(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.action(member, stop, id, false);
        return calls.list(member, stop);
    }

    @PostMapping("/voyage-stops/{stop}/boarding-calls/{id}/skip")
    public Object skip(@PathVariable long stop, @PathVariable long id, Principal actor) {
        long member = Long.parseLong(actor.getName());
        calls.action(member, stop, id, true);
        return calls.list(member, stop);
    }
}
