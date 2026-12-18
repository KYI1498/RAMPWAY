package com.project.rampway.vessels.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.vessels.admin.dto.VesselDto;
import com.project.rampway.vessels.admin.service.AdminVesselService;
import com.project.rampway.vessels.admin.service.VesselDeckService;

import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

import java.security.Principal;

// 선박 요청을 받아 서비스 처리 결과를 HTTP 응답으로 반환한다.
@AdminEndpoint
@RestController
@RequestMapping("/api/admin/vessels")
public class AdminVesselRestController {

    private final AdminVesselService service;
    private final VesselDeckService decks;

    public AdminVesselRestController(
            AdminVesselService service,
            VesselDeckService decks
    ) {
        this.service = service;
        this.decks = decks;
    }

    // 선박 기준정보를 관리자 페이지 단위로 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(defaultValue = "0")
            @Min(0) int page,

            @RequestParam(defaultValue = "20")
            @Min(1) @Max(100) int size
    ) {
        return ResponseEntity.ok(
                service.list(page, size)
        );
    }

    // 선박 기준정보 상세를 조회한다.
    @GetMapping("/{id}")
    public ResponseEntity<JsonNode> detail(
            @PathVariable @Positive long id
    ) {
        return ResponseEntity.ok(
                service.detail(id)
        );
    }

    // 선박 등록 요청을 처리한다.
    @PostMapping
    public ResponseEntity<JsonNode> create(
            @RequestBody VesselDto.Write input
    ) {
        return ResponseEntity.status(201)
                .body(service.create(input));
    }

    // 선박 기준정보 및 장비 설정 수정 요청을 처리한다.
    @PatchMapping("/{id}")
    public ResponseEntity<JsonNode> update(
            @PathVariable @Positive long id,
            @RequestBody JsonNode input
    ) {
        return ResponseEntity.ok(
                service.write(id, input)
        );
    }

    // 선박 갑판 기준정보를 관리자 페이지 단위로 조회한다.
    @GetMapping("/{id}/decks")
    public ResponseEntity<AdminPage<JsonNode>> listDecks(
            @PathVariable @Positive long id,

            @RequestParam(defaultValue = "0")
            @Min(0) int page,

            @RequestParam(defaultValue = "20")
            @Min(1) @Max(100) int size,

            Principal actor
    ) {
        return ResponseEntity.ok(
                decks.list(
                        Long.parseLong(actor.getName()),
                        id,
                        page,
                        size
                )
        );
    }

    // 선박 갑판 기준정보 상세를 조회한다.
    @GetMapping("/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> deckDetail(
            @PathVariable long id,
            @PathVariable long deckId,
            Principal actor
    ) {
        return ResponseEntity.ok(
                decks.detail(
                        Long.parseLong(actor.getName()),
                        id,
                        deckId
                )
        );
    }

    // 선박 갑판 등록 요청을 처리한다.
    @PostMapping("/{id}/decks")
    public ResponseEntity<JsonNode> createDeck(
            @PathVariable long id,
            @RequestBody JsonNode input
    ) {
        return ResponseEntity.status(201)
                .body(decks.write(id, null, input));
    }

    // 선박 갑판 수정 요청을 처리한다.
    @PatchMapping("/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> updateDeck(
            @PathVariable long id,
            @PathVariable long deckId,
            @RequestBody JsonNode input
    ) {
        return ResponseEntity.ok(
                decks.write(id, deckId, input)
        );
    }
}