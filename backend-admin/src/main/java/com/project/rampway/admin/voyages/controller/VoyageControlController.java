package com.project.rampway.admin.voyages.controller;

import com.project.rampway.admin.voyages.service.VoyageControlService;
import com.project.rampway.admin.voyages.service.VoyageControlService.DeadlineUpdate;
import com.project.rampway.admin.voyages.service.VoyageControlService.Deadlines;
import com.project.rampway.admin.voyages.service.VoyageControlService.SegmentUpdate;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;

import java.security.Principal;
import java.util.List;

// 운항 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
public class VoyageControlController {
    private final VoyageControlService operations;

    public VoyageControlController(VoyageControlService operations) {
        this.operations = operations;
    }

    // 기항지 마감 시각을 변경하고 기존 deadline_overrides에 전후 이력을 남긴다.
    @PatchMapping("/api/voyage-stops/{id}/deadlines")
    public ResponseEntity<Deadlines> changeDeadlines(
            @PathVariable @Positive long id,
            @Valid @RequestBody DeadlineUpdate request,
            Principal actor) {
        return ResponseEntity.ok(
                operations.changeDeadlines(Long.parseLong(actor.getName()), id, request));
    }

    // 구간 소속과 변경 가능 상태를 확인하고 OPEN·CLOSED·CANCELLED 상태를 일괄 반영한다.
    @PutMapping("/api/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> replaceSegmentStatuses(
            @PathVariable @Positive long id,
            @Valid @RequestBody SegmentConfiguration request,
            Principal actor) {
        return ResponseEntity.ok(
                operations.replaceSegmentStatuses(
                        Long.parseLong(actor.getName()), id, request.segments()));
    }

    public record SegmentConfiguration(
            @NotNull @Size(min = 1, max = 99) List<@NotNull @Valid SegmentUpdate> segments) {}
}
