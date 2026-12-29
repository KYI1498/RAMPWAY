package com.project.rampway.boarding.controller;

import com.project.rampway.boarding.service.FieldOperationContextService;
import com.project.rampway.common.web.AdminEndpoint;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.security.Principal;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/field-operation-context")
public class FieldOperationContextController {
    private final FieldOperationContextService contexts;
    public FieldOperationContextController(FieldOperationContextService contexts) { this.contexts = contexts; }

    @PostMapping("/{stop}")
    public ResponseEntity<?> select(@PathVariable long stop, Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(contexts.select(Long.parseLong(actor.getName()), stop));
    }

    @GetMapping
    public ResponseEntity<?> current(Principal actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(contexts.current(Long.parseLong(actor.getName())));
    }
}
