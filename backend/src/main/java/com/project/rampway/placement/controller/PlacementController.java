package com.project.rampway.placement.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.placement.dto.PlacementJobResponse;
import com.project.rampway.placement.dto.UnplacedVehicleResponse;
import com.project.rampway.placement.service.PlacementService;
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
import java.util.List;

/** 선박관리자의 배치안 조회·수정·검증·승인 API를 제공합니다. **/
@RestController
public class PlacementController {
    private final PlacementService placement;

    public PlacementController(PlacementService placement) {
        this.placement = placement;
    }

    /** 선박·갑판과 예약 차량의 현재 배치 입력을 조회합니다. */
    @GetMapping("/api/voyage-stops/{id}/placement-input")
    public ResponseEntity<JsonNode> input(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.input(actorId(actor), id));
    }

    /** 화면에 필요한 갑판 치수와 계획·실제 차량 위치를 함께 조회합니다. */
    @GetMapping("/api/voyage-stops/{id}/placement-scene")
    public ResponseEntity<JsonNode> scene(@PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long planId, Principal actor) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(placement.scene(actorId(actor), id, planId));
    }

    /** 기항지의 배치안 버전과 상태를 목록으로 조회합니다. */
    @GetMapping("/api/voyage-stops/{id}/placement-plans")
    public ResponseEntity<AdminPage<JsonNode>> list(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size, Principal actor) {
        return ResponseEntity.ok(placement.list(actorId(actor), id, page, size));
    }

    /** 현재 기항지 조건으로 수동 초안을 만듭니다. */
    @PostMapping("/api/placement-plans")
    public ResponseEntity<JsonNode> create(@Valid @RequestBody PlacementService.Draft body, Principal actor) {
        return ResponseEntity.status(201).body(placement.create(actorId(actor), body));
    }

    /** 선택한 배치안의 위치와 미배치 차량을 조회합니다. */
    @GetMapping("/api/placement-plans/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.detail(actorId(actor), id));
    }

    /** 배치안에 들어가지 못한 차량의 사유를 조회합니다. */
    @GetMapping("/api/placement-plans/{id}/unplaced-vehicles")
    public ResponseEntity<List<UnplacedVehicleResponse>> unplaced(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.unplaced(actorId(actor), id));
    }

    /** 초안의 현재 revision을 확인하고 차량 위치와 순서를 수정합니다. */
    @PatchMapping("/api/placement-plans/{id}/placements")
    public ResponseEntity<JsonNode> update(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body, Principal actor) {
        return ResponseEntity.ok(placement.change(actorId(actor), id, body, false));
    }

    /** 기존 안을 원본으로 삼아 새 버전의 초안을 만듭니다. */
    @PostMapping("/api/placement-plans/{id}/revisions")
    public ResponseEntity<JsonNode> revision(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body, Principal actor) {
        return ResponseEntity.status(201).body(placement.change(actorId(actor), id, body, true));
    }

    /** 최신 입력으로 후보안의 충돌·경계·중량·하선 조건을 검증합니다. */
    @PostMapping("/api/placement-plans/{id}/validate")
    public ResponseEntity<JsonNode> validate(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.validate(actorId(actor), id, body.revision()));
    }

    /** 검증을 통과한 실제 배치안을 승인하고 이전 승인안을 대체합니다. */
    @PostMapping("/api/placement-plans/{id}/approve")
    public ResponseEntity<JsonNode> approve(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, true));
    }

    /** 수정 가능한 초안을 사유와 함께 반려합니다. */
    @PostMapping("/api/placement-plans/{id}/reject")
    public ResponseEntity<JsonNode> reject(@PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body, Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, false));
    }

    /** 현재 입력으로 배치 추천을 요청하거나 비동기 작업을 등록합니다. */
    @PostMapping("/api/voyage-stops/{id}/placement-jobs")
    public ResponseEntity<JsonNode> recommend(@PathVariable @Positive long id,
            @RequestParam(defaultValue = "FINAL") PlacementService.Mode mode,
            @RequestParam(defaultValue = "false") boolean async, Principal actor) {
        if (async) {
            return ResponseEntity.accepted().body(placement.enqueue(actorId(actor), id, mode));
        }
        return ResponseEntity.status(201).body(placement.recommend(actorId(actor), id, mode));
    }

    /** 대기 중이거나 실행 중인 배치 작업의 결과 저장을 중단합니다. */
    @PostMapping("/api/placement-jobs/{id}/cancel")
    public ResponseEntity<JsonNode> cancel(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.cancel(actorId(actor), id));
    }

    /** 비동기 작업의 진행 상태를 조회합니다. */
    @GetMapping("/api/placement-jobs/{id}")
    public ResponseEntity<PlacementJobResponse> job(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.jobStatus(actorId(actor), id));
    }

    /** 저장된 작업 결과와 배치 후보를 조회합니다. */
    @GetMapping("/api/placement-jobs/{id}/result")
    public ResponseEntity<JsonNode> result(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.result(actorId(actor), id));
    }

    private static long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
    }
}
