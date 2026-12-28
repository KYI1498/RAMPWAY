package com.project.rampway.placement.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.placement.admin.dto.PlacementJobResponse;
import com.project.rampway.placement.admin.dto.PlacementGenerationProgress;
import com.project.rampway.placement.admin.dto.UnplacedVehicleResponse;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.placement.admin.service.PlacementJobService;
import com.project.rampway.boarding.service.DemoBoardingBroadcastService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

// 차량 배치 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
public class PlacementController {
    private final PlacementService placement;
    private final PlacementJobService jobs;
    private final DemoBoardingBroadcastService demoBroadcasts;

    public PlacementController(PlacementService placement, PlacementJobService jobs,
            DemoBoardingBroadcastService demoBroadcasts) {
        this.placement = placement;
        this.jobs = jobs;
        this.demoBroadcasts = demoBroadcasts;
    }

    // 담당 선박의 제원·활성 갑판·예약 차량을 배치 입력으로 조회한다.
    @GetMapping("/api/voyage-stops/{id}/placement-input")
    public ResponseEntity<JsonNode> input(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.input(actorId(actor), id));
    }

    // 같은 읽기 스냅샷에서 계획 좌표와 실제 기록 좌표를 구분하여 배치 화면을 구성한다.
    @GetMapping("/api/voyage-stops/{id}/whitelist-space")
    public ResponseEntity<com.project.rampway.placement.admin.dto.PlacementDtos.WhitelistSpaceStatus>
            whitelistSpace(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.whitelistSpaceStatus(actorId(actor), id));
    }

    @GetMapping("/api/voyage-stops/{id}/placement-scene")
    public ResponseEntity<JsonNode> scene(
            @PathVariable @Positive long id,
            @RequestParam(required = false) @Positive Long planId,
            Principal actor) {
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(placement.scene(actorId(actor), id, planId));
    }

    // 시연 전용 가상 배치를 계산하며 실제 배치안이나 운항 상태는 저장하지 않는다.
    @PostMapping("/api/voyage-stops/{id}/placement-demo")
    public ResponseEntity<JsonNode> demo(@PathVariable @Positive long id, Principal actor) {
        long member = actorId(actor);
        var result = (tools.jackson.databind.node.ObjectNode) placement.demoPreview(member, id);
        result.put("previewId", demoBroadcasts.register(member, id, result.path("placements")));
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(result);
    }

    // 담당 기항지의 배치안을 버전 순서로 조회한다.
    @GetMapping("/api/voyage-stops/{id}/placement-plans")
    public ResponseEntity<AdminPage<JsonNode>> list(
            @PathVariable @Positive long id,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            Principal actor) {
        return ResponseEntity.ok(placement.list(actorId(actor), id, page, size));
    }

    // 수동 배치의 차량·갑판·좌표를 검증해 새 버전 초안을 저장한다.
    @PostMapping("/api/placement-plans")
    public ResponseEntity<JsonNode> create(
            @Valid @RequestBody PlacementService.Draft body, Principal actor) {
        return ResponseEntity.status(201).body(placement.create(actorId(actor), body));
    }

    // 담당 범위를 확인해 배치안·좌표·미배치 사유를 함께 조회한다.
    @GetMapping("/api/placement-plans/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.detail(actorId(actor), id));
    }

    // 담당 배치안의 미배치 차량과 사유를 조회한다.
    @GetMapping("/api/placement-plans/{id}/unplaced-vehicles")
    public ResponseEntity<List<UnplacedVehicleResponse>> unplaced(
            @PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.unplaced(actorId(actor), id));
    }

    // 현재 revision을 검사해 초안 배치를 교체한다.
    // revision을 올리고 이전 검증 결과를 무효화한다.
    @PatchMapping("/api/placement-plans/{id}/placements")
    public ResponseEntity<JsonNode> update(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body,
            Principal actor) {
        return ResponseEntity.ok(placement.change(actorId(actor), id, body, false));
    }

    // 현재 revision을 검사해 초안 배치를 교체한다.
    // revision을 올리고 이전 검증 결과를 무효화한다.
    @PostMapping("/api/placement-plans/{id}/revisions")
    public ResponseEntity<JsonNode> revision(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body,
            Principal actor) {
        return ResponseEntity.status(201).body(placement.change(actorId(actor), id, body, true));
    }

    // 수동 좌표를 안전 검증한 뒤 원본을 보존하는 새 초안을 저장한다.
    @PostMapping("/api/placement-plans/{id}/validated-revisions")
    public ResponseEntity<JsonNode> validatedRevision(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Revision body,
            Principal actor) {
        return ResponseEntity.status(201).body(placement.change(actorId(actor), id, body, true));
    }

    // 검증 입력을 읽은 뒤 DB 트랜잭션 밖에서 AI를 호출하고 최신 revision에만 결과를 반영한다.
    @PostMapping("/api/placement-plans/{id}/validate")
    public ResponseEntity<JsonNode> validate(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body,
            Principal actor) {
        return ResponseEntity.ok(placement.validate(actorId(actor), id, body.revision()));
    }

    // 가상 배치 승인과 오래된 입력을 차단하고 검증된 초안을 승인하거나 사유와 함께 반려한다.
    @PostMapping("/api/placement-plans/{id}/approve")
    public ResponseEntity<JsonNode> approve(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body,
            Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, true));
    }

    // 가상 배치 승인과 오래된 입력을 차단하고 검증된 초안을 승인하거나 사유와 함께 반려한다.
    @PostMapping("/api/placement-plans/{id}/reject")
    public ResponseEntity<JsonNode> reject(
            @PathVariable @Positive long id,
            @Valid @RequestBody PlacementService.Decision body,
            Principal actor) {
        return ResponseEntity.ok(placement.decide(actorId(actor), id, body, false));
    }

    // 최신 입력으로 AI 추천을 요청하고 저장 시 입력이 그대로인지 재검사한다.
    @PostMapping("/api/voyage-stops/{id}/placement-jobs")
    public ResponseEntity<JsonNode> recommend(
            @PathVariable @Positive long id,
            @RequestParam(defaultValue = "FINAL") PlacementService.Mode mode,
            @RequestParam(defaultValue = "false") boolean async,
            Principal actor) {
        if (async) {
            return ResponseEntity.accepted().body(placement.enqueue(actorId(actor), id, mode));
        }
        return ResponseEntity.status(201).body(placement.recommend(actorId(actor), id, mode));
    }

    // 같은 입력을 로컬 파일로 남기고 메모리에서만 재현한다.
    @PostMapping("/api/voyage-stops/{id}/placement-diagnostics")
    public ResponseEntity<JsonNode> diagnose(
            @PathVariable @Positive long id,
            @RequestParam(defaultValue = "FINAL") PlacementService.Mode mode,
            Principal actor) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(placement.diagnose(actorId(actor), id, mode));
    }

    // 담당 QUEUED·RUNNING 작업만 취소한다.
    // 취소 작업의 결과는 승인할 수 없다.
    @PostMapping("/api/placement-jobs/{id}/cancel")
    public ResponseEntity<JsonNode> cancel(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.cancel(actorId(actor), id));
    }

    // 담당 범위의 AI 작업 진행 상태를 조회한다.
    @GetMapping("/api/placement-jobs/{id}")
    public ResponseEntity<PlacementJobResponse> job(
            @PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.jobStatus(actorId(actor), id));
    }

    // 3D 화면에서 입력 스냅샷 전체 없이 작업 상태와 차량 수를 조회한다.
    @GetMapping("/api/placement-jobs/{id}/progress")
    public ResponseEntity<PlacementGenerationProgress> generationProgress(
            @PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(PlacementGenerationProgress.from(placement.jobStatus(actorId(actor), id), jobs.failureDetails(id)));
    }

    @GetMapping("/api/voyage-stops/{id}/placement-generation")
    public ResponseEntity<PlacementGenerationProgress> activeGeneration(
            @PathVariable @Positive long id, Principal actor) {
        var progress = placement.activeGeneration(actorId(actor), id);
        return progress.map(value -> ResponseEntity.ok()
                        .cacheControl(org.springframework.http.CacheControl.noStore()).body(value))
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PostMapping("/api/voyage-stops/{id}/placement-generation")
    public ResponseEntity<PlacementGenerationProgress> startGeneration(
            @PathVariable @Positive long id,
            @RequestParam(defaultValue = "FINAL") PlacementService.Mode mode,
            Principal actor) {
        long actorId = actorId(actor);
        if (mode == PlacementService.Mode.VIRTUAL) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "Choose FINAL or REARRANGEMENT.");
        }
        var job = placement.enqueue(actorId, id, mode);
        return ResponseEntity.accepted()
                .cacheControl(org.springframework.http.CacheControl.noStore())
                .body(PlacementGenerationProgress.from(placement.jobStatus(actorId, job.path("id").asLong())));
    }

    // 담당 범위의 AI 작업 결과와 추천 후보를 조회한다.
    @GetMapping("/api/placement-jobs/{id}/result")
    public ResponseEntity<JsonNode> result(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(placement.result(actorId(actor), id));
    }

    private static long actorId(Principal actor) {
        return Long.parseLong(actor.getName());
    }
}
