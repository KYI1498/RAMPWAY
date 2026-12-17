package com.project.rampway.fares.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.fares.admin.dto.FareDto;
import com.project.rampway.fares.admin.service.AdminFareService;

import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

// 운임 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/fares")
public class AdminFareRestController {
    private final AdminFareService service;

    public AdminFareRestController(AdminFareService service) {
        this.service = service;
    }

    // 운임 기준정보를 관리자 페이지 단위로 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(service.list(page, size));
    }

    // 운임 기준정보 상세를 조회한다.
    @GetMapping("/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id) {
        return ResponseEntity.ok(service.detail(id));
    }

    // 운임 등록 입력을 검증해 기준정보를 저장한다.
    @PostMapping
    public ResponseEntity<JsonNode> create(
            @RequestBody FareDto.Write input) {
        return ResponseEntity.status(201).body(service.create(input));
    }

    // 운임 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @PatchMapping("/{id}")
    public ResponseEntity<JsonNode> update(
            @PathVariable @Positive long id, @RequestBody JsonNode input) {
        return ResponseEntity.ok(service.write(id, input));
    }
}
