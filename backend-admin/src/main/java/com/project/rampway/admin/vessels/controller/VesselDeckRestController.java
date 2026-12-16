package com.project.rampway.admin.vessels.controller;

import com.project.rampway.admin.common.dto.AdminPage;
import com.project.rampway.admin.vessels.service.VesselDeckService;

import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

import java.security.Principal;

// 선박 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
@RequestMapping("/api/vessels/{id}/decks")
public class VesselDeckRestController {
    private final VesselDeckService decks;

    public VesselDeckRestController(VesselDeckService decks) {
        this.decks = decks;
    }

    // 선박 갑판 기준정보를 관리자 페이지 단위로 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(
            @PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        return ResponseEntity.ok(decks.list(Long.parseLong(actor.getName()), id, page, size));
    }

    // 선박 갑판 기준정보 상세를 조회한다.
    @GetMapping("/{deckId}")
    public ResponseEntity<JsonNode> detail(
            @PathVariable long id, @PathVariable long deckId, Principal actor) {
        return ResponseEntity.ok(decks.detail(Long.parseLong(actor.getName()), id, deckId));
    }

    // 선박 갑판 등록 입력을 검증해 기준정보를 저장한다.
    @PostMapping
    public ResponseEntity<JsonNode> create(@PathVariable long id, @RequestBody JsonNode input) {
        return ResponseEntity.status(201).body(decks.write(id, null, input));
    }

    // 선박 갑판 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @PatchMapping("/{deckId}")
    public ResponseEntity<JsonNode> update(
            @PathVariable long id, @PathVariable long deckId, @RequestBody JsonNode input) {
        return ResponseEntity.ok(decks.write(id, deckId, input));
    }
}
