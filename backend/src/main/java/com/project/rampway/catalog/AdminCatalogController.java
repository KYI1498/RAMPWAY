package com.project.rampway.catalog;

import com.project.rampway.access.dto.AdminPage;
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

    @GetMapping("/api/{kind:vessels|ports|voyages}")
    public ResponseEntity<AdminPage<JsonNode>> list(@PathVariable String kind,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(catalog.list(kind, null, page, size));
    }

    @GetMapping("/api/{kind:vessels|ports|voyages}/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable String kind, @PathVariable long id) {
        return ResponseEntity.ok(catalog.detail(kind, null, id));
    }

    @PostMapping("/api/{kind:vessels|ports|voyages}")
    public ResponseEntity<JsonNode> create(@PathVariable String kind, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(catalog.write(kind, null, null, body));
    }

    @PatchMapping("/api/{kind:vessels|ports|voyages}/{id}")
    public ResponseEntity<JsonNode> update(@PathVariable String kind, @PathVariable long id, @RequestBody JsonNode body) {
        return ResponseEntity.ok(catalog.write(kind, null, id, body));
    }

    @GetMapping("/api/vessels/{id}/decks")
    public ResponseEntity<AdminPage<JsonNode>> decks(@PathVariable long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        catalog.requireDeckRead(Long.parseLong(actor.getName()), id);
        return ResponseEntity.ok(catalog.list("decks", id, page, size));
    }

    @GetMapping("/api/vessels/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> deck(@PathVariable long id, @PathVariable long deckId, Principal actor) {
        catalog.requireDeckRead(Long.parseLong(actor.getName()), id);
        return ResponseEntity.ok(catalog.detail("decks", id, deckId));
    }

    @PostMapping("/api/vessels/{id}/decks")
    public ResponseEntity<JsonNode> createDeck(@PathVariable long id, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(catalog.write("decks", id, null, body));
    }

    @PatchMapping("/api/vessels/{id}/decks/{deckId}")
    public ResponseEntity<JsonNode> updateDeck(
            @PathVariable long id, @PathVariable long deckId, @RequestBody JsonNode body) {
        return ResponseEntity.ok(catalog.write("decks", id, deckId, body));
    }

    @GetMapping("/api/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> stops(@PathVariable long id) {
        return ResponseEntity.ok(catalog.stops(id));
    }

    @GetMapping("/api/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> segments(@PathVariable long id) {
        return ResponseEntity.ok(catalog.segments(id));
    }

    @PutMapping("/api/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> configure(@PathVariable long id, @RequestBody JsonNode body) {
        return ResponseEntity.ok(catalog.configure(id, body));
    }
}
