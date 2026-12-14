package com.project.rampway.placement;

import com.project.rampway.access.dto.AdminPage;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.security.Principal;

/** 선박관리자의 배치안 조회·수정·검증·승인 API를 제공합니다. */
@RestController
public class PlacementController {
    private final PlacementService placement;

    public PlacementController(PlacementService placement) {
        this.placement = placement;
    }

    @GetMapping("/api/voyage-stops/{id}/placement-input")
    public ResponseEntity<JsonNode> input(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.input(actorId(actor), id));
    }

    @GetMapping("/api/voyage-stops/{id}/placement-plans")
    public ResponseEntity<AdminPage<JsonNode>> list(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size, Principal actor) {
        return ResponseEntity.ok(placement.list(actorId(actor), id, page, size));
    }

    @PostMapping("/api/placement-plans")
    public ResponseEntity<JsonNode> create(@Valid @RequestBody PlacementService.Draft body, Principal actor) {
        return ResponseEntity.status(201).body(placement.create(actorId(actor), body));
    }

    @GetMapping("/api/placement-plans/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.detail(actorId(actor), id));
    }

    @GetMapping("/api/placement-plans/{id}/unplaced-vehicles")
    public ResponseEntity<JsonNode> unplaced(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.detail(actorId(actor), id).path("unplacedVehicles"));
    }

    @PatchMapping("/api/placement-plans/{id}/placements")
    public ResponseEntity<JsonNode> update(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body, Principal actor) {
        return ResponseEntity.ok(placement.change(actorId(actor), id, body, false));
    }

    @PostMapping("/api/placement-plans/{id}/revisions")
    public ResponseEntity<JsonNode> revision(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body, Principal actor) {
        return ResponseEntity.status(201).body(placement.change(actorId(actor), id, body, true));
    }

    @PostMapping("/api/placement-plans/{id}/validate")
    public ResponseEntity<JsonNode> validate(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.validate(actorId(actor), id, body.revision()));
    }

    @PostMapping("/api/placement-plans/{id}/approve")
    public ResponseEntity<JsonNode> approve(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, true));
    }

    @PostMapping("/api/placement-plans/{id}/reject")
    public ResponseEntity<JsonNode> reject(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, false));
    }

    @PostMapping("/api/voyage-stops/{id}/placement-jobs")
    public ResponseEntity<JsonNode> recommend(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "FINAL") PlacementService.Mode mode, Principal actor) {
        return ResponseEntity.status(201).body(placement.recommend(actorId(actor), id, mode));
    }

    @GetMapping("/api/placement-jobs/{id}")
    public ResponseEntity<JsonNode> job(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.job(actorId(actor), id, false));
    }

    @GetMapping("/api/placement-jobs/{id}/result")
    public ResponseEntity<JsonNode> result(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.job(actorId(actor), id, true));
    }

    private static long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
    }
}
