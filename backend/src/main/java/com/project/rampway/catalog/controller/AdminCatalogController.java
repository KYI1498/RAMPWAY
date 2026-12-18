package com.project.rampway.catalog.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.catalog.service.AdminCatalogService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import java.security.Principal;
import java.util.List;

/** 운항 기준정보의 조회와 최고관리자 등록·수정 API를 제공합니다. */
@RestController
public class AdminCatalogController {
    private final AdminCatalogService catalog;

    public AdminCatalogController(AdminCatalogService catalog) {
        this.catalog = catalog;
    }

    /** 선박·항구·운항·차량 모델·운임 기준 정보 목록을 조회합니다. */
    @GetMapping("/api/{kind:vessels|ports|voyages|vehicle-models|fares}")
    public ResponseEntity<AdminPage<JsonNode>> list(@PathVariable String kind,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(catalog.list(kind, null, page, size));
    }

    /** 지정한 종류의 기준 정보 상세를 조회합니다. */
    @GetMapping("/api/{kind:vessels|ports|voyages|vehicle-models|fares}/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable String kind, @PathVariable long id) {
        return ResponseEntity.ok(catalog.detail(kind, null, id));
    }

    /** 최고 관리자 권한으로 해당 종류의 기준 정보를 등록합니다. */
    @PostMapping("/api/{kind:vessels|ports|voyages|vehicle-models|fares}")
    public ResponseEntity<JsonNode> create(@PathVariable String kind, @RequestBody JsonNode body, Principal actor) {
        var result = "voyages".equals(kind) ? catalog.writeVoyage(Long.parseLong(actor.getName()), null, body)
                : catalog.write(kind, null, null, body);
        return ResponseEntity.status(201).body(result);
    }

    /** 기존 기준 정보를 수정하며 운항 변경은 감사 이력에 기록합니다. */
    @PatchMapping("/api/{kind:vessels|ports|voyages|vehicle-models|fares}/{id}")
    public ResponseEntity<JsonNode> update(@PathVariable String kind, @PathVariable long id, @RequestBody JsonNode body, Principal actor) {
        var result = "voyages".equals(kind) ? catalog.writeVoyage(Long.parseLong(actor.getName()), id, body)
                : catalog.write(kind, null, id, body);
        return ResponseEntity.ok(result);
    }

    /** 조회 범위를 확인한 뒤 선박의 갑판 목록을 반환합니다. */
    @GetMapping("/api/vessels/{id}/decks")
    public ResponseEntity<AdminPage<JsonNode>> decks(@PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        catalog.requireDeckRead(Long.parseLong(actor.getName()), id);
        return ResponseEntity.ok(catalog.list("decks", id, page, size));
    }

    /** 선박 담당 범위를 확인한 뒤 특정 갑판의 정보를 조회합니다. */
    @GetMapping("/api/vessels/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> deck(@PathVariable long id, @PathVariable long deckId, Principal actor) {
        catalog.requireDeckRead(Long.parseLong(actor.getName()), id);
        return ResponseEntity.ok(catalog.detail("decks", id, deckId));
    }

    /** 선박에 갑판 사양과 배치 경계를 등록합니다. */
    @PostMapping("/api/vessels/{id}/decks")
    public ResponseEntity<JsonNode> createDeck(@PathVariable long id, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(catalog.write("decks", id, null, body));
    }

    /** 기존 갑판의 사양이나 배치 정보를 수정합니다. */
    @PatchMapping("/api/vessels/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> updateDeck(
            @PathVariable long id, @PathVariable long deckId, @RequestBody JsonNode body) {
        return ResponseEntity.ok(catalog.write("decks", id, deckId, body));
    }

    /** 운항의 기항지를 순서대로 조회합니다. */
    @GetMapping("/api/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> stops(@PathVariable long id) {
        return ResponseEntity.ok(catalog.stops(id));
    }

    /** 운항의 구간과 각 구간의 상태를 조회합니다. */
    @GetMapping("/api/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> segments(@PathVariable long id) {
        return ResponseEntity.ok(catalog.segments(id));
    }

    /** 시작 전 운항의 기항지와 연결 구간을 다시 구성합니다. */
    @PutMapping("/api/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> configure(@PathVariable long id, @RequestBody JsonNode body, Principal actor) {
        return ResponseEntity.ok(catalog.configure(Long.parseLong(actor.getName()), id, body));
    }
}
