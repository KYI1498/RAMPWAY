package com.project.rampway.plates.admin.controller;

import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.plates.admin.dto.AiPlateImport;
import com.project.rampway.plates.admin.service.AiPlateImportService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.Map;

@AdminEndpoint
@RestController
@RequestMapping("/api/admin/plate-logs")
public class AiPlateImportController {
    private final AiPlateImportService service;

    public AiPlateImportController(AiPlateImportService service) {
        this.service = service;
    }

    @PostMapping("/ai-import")
    public ResponseEntity<Map<String, Object>> importResult(
            @Valid @RequestBody AiPlateImport input, Principal actor) {
        return ResponseEntity.ok(service.importResult(Long.parseLong(actor.getName()), input));
    }
}
