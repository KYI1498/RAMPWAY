package com.project.rampway.access.controller;

import com.project.rampway.access.dto.AccessAuditResponse;
import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.dto.AssignmentResponse;
import com.project.rampway.access.service.AssignmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.security.Principal;

import static com.project.rampway.access.domain.AssignmentType.STOP;
import static com.project.rampway.access.domain.AssignmentType.VESSEL;

/** 최고관리자의 선박·기항지 배정과 감사 이력 조회 API를 제공합니다. */
@RestController
@RequestMapping("/api/admin")
public class AdminAssignmentController {
    private final AssignmentService assignments;

    public AdminAssignmentController(AssignmentService assignments) {
        this.assignments = assignments;
    }

    /** 역할에 맞게 배정된 선박 담당자의 현재·종료 기록을 조회합니다. */
    @GetMapping("/vessel-assignments")
    public ResponseEntity<AdminPage<AssignmentResponse>> vessels(
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(required = false) @Positive Long vesselId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(AdminPage.from(
                assignments.list(VESSEL, memberId, vesselId, null, active, PageRequest.of(page, size))));
    }

    /** 활성 선박 관리자에게 선박을 배정합니다. */
    @PostMapping("/vessel-assignments")
    public ResponseEntity<AssignmentResponse> assignVessel(@Valid @RequestBody VesselRequest body, Principal actor) {
        var result = assignments.assign(VESSEL, Long.parseLong(actor.getName()), body.memberId(), body.vesselId());
        return ResponseEntity.created(URI.create("/api/admin/vessel-assignments/" + result.id())).body(result);
    }

    /** 선박 배정의 종료 시각을 기록해 기존 이력을 보존합니다. */
    @DeleteMapping("/vessel-assignments/{id}")
    public ResponseEntity<Void> endVessel(@PathVariable @Positive long id, Principal actor) {
        assignments.end(VESSEL, Long.parseLong(actor.getName()), id);
        return ResponseEntity.noContent().build();
    }

    /** 현장 관리자의 기항지 배정을 운항과 활성 여부로 조회합니다. */
    @GetMapping("/stop-assignments")
    public ResponseEntity<AdminPage<AssignmentResponse>> stops(
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(required = false) @Positive Long voyageId,
            @RequestParam(required = false) @Positive Long voyageStopId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(AdminPage.from(
                assignments.list(STOP, memberId, voyageStopId, voyageId, active, PageRequest.of(page, size))));
    }

    /** 활성 현장 관리자에게 운항 기항지를 배정합니다. */
    @PostMapping("/stop-assignments")
    public ResponseEntity<AssignmentResponse> assignStop(@Valid @RequestBody StopRequest body, Principal actor) {
        var result = assignments.assign(STOP, Long.parseLong(actor.getName()), body.memberId(), body.voyageStopId());
        return ResponseEntity.created(URI.create("/api/admin/stop-assignments/" + result.id())).body(result);
    }

    /** 기항지 배정을 종료해 이후 담당 범위에서 제외합니다. */
    @DeleteMapping("/stop-assignments/{id}")
    public ResponseEntity<Void> endStop(@PathVariable @Positive long id, Principal actor) {
        assignments.end(STOP, Long.parseLong(actor.getName()), id);
        return ResponseEntity.noContent().build();
    }

    /** 회원 역할·상태·배정 변경 기록을 조회합니다. */
    @GetMapping("/access-audits")
    public ResponseEntity<AdminPage<AccessAuditResponse>> audits(
            @RequestParam(required = false) @Positive Long targetMemberId,
            @RequestParam(required = false) @Size(max = 30) String action,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(AdminPage.from(assignments.audits(targetMemberId, action, PageRequest.of(page, size))));
    }

    public record VesselRequest(@NotNull @Positive Long memberId, @NotNull @Positive Long vesselId) {}
    public record StopRequest(@NotNull @Positive Long memberId, @NotNull @Positive Long voyageStopId) {}
}
