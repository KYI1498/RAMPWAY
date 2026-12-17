package com.project.rampway.ports.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.ports.admin.dto.PortDto;
import com.project.rampway.ports.admin.service.AdminPortService;

import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

// 항구 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/ports")
public class AdminPortRestController {
    private final AdminPortService service;

    public AdminPortRestController(AdminPortService service) {
        this.service = service;
    }

    // 항구 기준정보를 관리자 페이지 단위로 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(service.list(page, size));
    }

    // 항구 기준정보 상세를 조회한다.
    @GetMapping("/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id) {
        return ResponseEntity.ok(service.detail(id));
    }

    // 항구 등록 입력을 검증해 기준정보를 저장한다.
    @PostMapping
    public ResponseEntity<JsonNode> create(
            @RequestBody PortDto.Write input) {
        return ResponseEntity.status(201).body(service.create(input));
    }

    // 항구 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @PatchMapping("/{id}")
    public ResponseEntity<JsonNode> update(
            @PathVariable @Positive long id, @RequestBody JsonNode input) {
        return ResponseEntity.ok(service.write(id, input));
    }
}
