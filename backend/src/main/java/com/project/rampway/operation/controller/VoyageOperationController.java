package com.project.rampway.operation.controller;

import com.project.rampway.operation.service.VoyageOperationService;
import com.project.rampway.operation.service.VoyageOperationService.VoyageProgress;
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

/** 선박관리자가 운항을 진행하고 현재 기항지와 적재 현황을 확인하는 API를 제공합니다. */
@RestController
@RequestMapping("/api/admin/voyages/{id}/operations")
public class VoyageOperationController {
    private final VoyageOperationService voyages;

    public VoyageOperationController(VoyageOperationService voyages) {
        this.voyages = voyages;
    }

    /** 배정 선박 운항의 현재·다음 기항지와 적재 상태를 조회합니다. */
    @GetMapping
    public ResponseEntity<VoyageProgress> status(@PathVariable @Positive long id, Principal actor) {
        return ResponseEntity.ok(voyages.status(Long.parseLong(actor.getName()), id));
    }

    /** 운항편을 잠그고 현재 기항지에 유효한 상태 변경을 적용합니다. */
    @PatchMapping
    public ResponseEntity<VoyageProgress> transition(@PathVariable @Positive long id,
            @Valid @RequestBody TransitionRequest request, Principal actor) {
        long actorId = Long.parseLong(actor.getName());
        var progress = voyages.transition(actorId, id, request.voyageStopId(), request.action());
        return ResponseEntity.ok(progress);
    }

    public record TransitionRequest(@NotNull @Positive Long voyageStopId, @NotNull VoyageOperationService.Action action) {}
}
