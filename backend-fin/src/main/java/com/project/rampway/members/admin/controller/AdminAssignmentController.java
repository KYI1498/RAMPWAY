package com.project.rampway.members.admin.controller;

import static com.project.rampway.members.admin.entity.AssignmentType.STOP;
import static com.project.rampway.members.admin.entity.AssignmentType.VESSEL;

import com.project.rampway.common.dto.AccessAuditResponse;
import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.dto.AssignmentResponse;
import com.project.rampway.members.admin.service.AssignmentService;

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

// 회원·관리자 계정 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin")
public class AdminAssignmentController {
    private final AssignmentService assignments;

    public AdminAssignmentController(AssignmentService assignments) {
        this.assignments = assignments;
    }

    // 회원·배정 대상·운항·종료 여부로 선박 또는 기항지 담당 배정을 페이지 조회한다.
    @GetMapping("/vessel-assignments")
    public ResponseEntity<AdminPage<AssignmentResponse>> vessels(
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(required = false) @Positive Long vesselId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(
                AdminPage.from(
                        assignments.list(
                                VESSEL,
                                memberId,
                                vesselId,
                                null,
                                active,
                                PageRequest.of(page, size))));
    }

    // 계정 역할·대상 존재 여부와 중복 활성 배정을 검사하여 담당 배정·감사 이력을 저장한다.
    @PostMapping("/vessel-assignments")
    public ResponseEntity<AssignmentResponse> assignVessel(
            @Valid @RequestBody VesselRequest body, Principal actor) {
        var result =
                assignments.assign(
                        VESSEL, Long.parseLong(actor.getName()), body.memberId(), body.vesselId());
        return ResponseEntity.created(URI.create("/api/admin/vessel-assignments/" + result.id()))
                .body(result);
    }

    // 계정과 배정을 잠가 담당 배정을 종료한다.
    // 이미 종료한 배정에는 이력을 중복 생성하지 않는다.
    @DeleteMapping("/vessel-assignments/{id}")
    public ResponseEntity<Void> endVessel(@PathVariable @Positive long id, Principal actor) {
        assignments.end(VESSEL, Long.parseLong(actor.getName()), id);
        return ResponseEntity.noContent().build();
    }

    // 회원·배정 대상·운항·종료 여부로 선박 또는 기항지 담당 배정을 페이지 조회한다.
    @GetMapping("/stop-assignments")
    public ResponseEntity<AdminPage<AssignmentResponse>> stops(
            @RequestParam(required = false) @Positive Long memberId,
            @RequestParam(required = false) @Positive Long voyageId,
            @RequestParam(required = false) @Positive Long voyageStopId,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(
                AdminPage.from(
                        assignments.list(
                                STOP,
                                memberId,
                                voyageStopId,
                                voyageId,
                                active,
                                PageRequest.of(page, size))));
    }

    // 계정 역할·대상 존재 여부와 중복 활성 배정을 검사하여 담당 배정·감사 이력을 저장한다.
    @PostMapping("/stop-assignments")
    public ResponseEntity<AssignmentResponse> assignStop(
            @Valid @RequestBody StopRequest body, Principal actor) {
        var result =
                assignments.assign(
                        STOP,
                        Long.parseLong(actor.getName()),
                        body.memberId(),
                        body.voyageStopId());
        return ResponseEntity.created(URI.create("/api/admin/stop-assignments/" + result.id()))
                .body(result);
    }

    // 계정과 배정을 잠가 담당 배정을 종료한다.
    // 이미 종료한 배정에는 이력을 중복 생성하지 않는다.
    @DeleteMapping("/stop-assignments/{id}")
    public ResponseEntity<Void> endStop(@PathVariable @Positive long id, Principal actor) {
        assignments.end(STOP, Long.parseLong(actor.getName()), id);
        return ResponseEntity.noContent().build();
    }

    // 회원·작업 종류별 권한 변경 감사 이력을 페이지 조회한다.
    @GetMapping("/access-audits")
    public ResponseEntity<AdminPage<AccessAuditResponse>> audits(
            @RequestParam(required = false) @Positive Long targetMemberId,
            @RequestParam(required = false) @Size(max = 30) String action,
            @RequestParam(required = false) @Size(max = 100) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(
                AdminPage.from(
                        assignments.audits(targetMemberId, action, keyword, PageRequest.of(page, size,
                                org.springframework.data.domain.Sort.by(
                                        org.springframework.data.domain.Sort.Direction.DESC, "createdAt", "id")))));
    }

    public record VesselRequest(
            @NotNull @Positive Long memberId, @NotNull @Positive Long vesselId) {}

    public record StopRequest(
            @NotNull @Positive Long memberId, @NotNull @Positive Long voyageStopId) {}
}
