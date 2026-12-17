package com.project.rampway.voyages.admin.controller;

import com.project.rampway.voyages.admin.service.VoyageOperationService;
import com.project.rampway.voyages.admin.service.VoyageOperationService.VoyageProgress;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

// 운항 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/voyages/{id}/operations")
public class VoyageOperationController {
    private final VoyageOperationService voyages;

    public VoyageOperationController(VoyageOperationService voyages) {
        this.voyages = voyages;
    }

    // 담당 선박 운항의 현재·다음 기항지와 적재 중량·갑판별 면적을 조회한다.
    @GetMapping
    public ResponseEntity<VoyageProgress> status(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(voyages.status(Long.parseLong(actor.getName()), id));
    }

    // 운항을 잠가 시작·출항·입항·승선 개방·종료 순서를 검증한다.
    // 출항·종료 전에 필요한 승하선 완료 여부를 검사한다.
    @PatchMapping
    public ResponseEntity<VoyageProgress> transition(
            @PathVariable @Positive long id,
            @Valid @RequestBody TransitionRequest request,
            Principal actor) {
        long actorId = Long.parseLong(actor.getName());
        var progress = voyages.transition(actorId, id, request.voyageStopId(), request.action());
        return ResponseEntity.ok(progress);
    }

    public record TransitionRequest(
            @NotNull @Positive Long voyageStopId, @NotNull VoyageOperationService.Action action) {}
}
