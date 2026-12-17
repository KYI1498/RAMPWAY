package com.project.rampway.members.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.members.admin.entity.MemberStatus;
import com.project.rampway.members.admin.dto.AdminMemberResponse;
import com.project.rampway.members.admin.dto.ManagerRequest;
import com.project.rampway.members.admin.service.AdminMemberService;
import com.project.rampway.security.AdminRole;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

// 회원·관리자 계정 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberController {
    private final AdminMemberService members;

    public AdminMemberController(AdminMemberService members) {
        this.members = members;
    }

    // 최고 관리자가 역할·상태·검색어로 전체 회원을 페이지 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<AdminMemberResponse>> list(
            @RequestParam(required = false) AdminRole role,
            @RequestParam(required = false) MemberStatus status,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Authentication actor) {
        var result =
                members.list(
                        role,
                        status,
                        keyword,
                        PageRequest.of(page, size, Sort.by("id").descending()));
        return ResponseEntity.ok(AdminPage.from(result));
    }

    // 최고 관리자가 허용된 현장·선박 관리자 계정을 생성하고 비밀번호를 해시한다.
    // 일반 회원가입 API가 아니다.
    @PostMapping
    public ResponseEntity<AdminMemberResponse> createManager(
            @Valid @RequestBody ManagerRequest body, Principal actor) {
        return ResponseEntity.status(201)
                .body(
                        members.createManager(
                                Long.parseLong(actor.getName()),
                                body.loginId(),
                                body.email(),
                                body.name(),
                                body.phoneNumber(),
                                body.role(),
                                body.password()));
    }

    // 관리 대상 관리자 계정의 이름·연락처를 변경한다.
    @PatchMapping("/{id}/profile")
    public ResponseEntity<AdminMemberResponse> updateManager(
            @PathVariable @Positive long id,
            @Valid @RequestBody ManagerProfile body,
            Principal actor) {
        return ResponseEntity.ok(
                members.updateManagerProfile(
                        Long.parseLong(actor.getName()), id, body.name(), body.phoneNumber()));
    }

    // 담당 배정을 먼저 종료·반영한 뒤 역할을 바꿔 FK 충돌을 방지한다.
    // 세션을 폐기하고 변경 전후 감사 이력을 저장한다.
    @PatchMapping("/{id}/role")
    public ResponseEntity<AdminMemberResponse> changeRole(
            @PathVariable @Positive long id,
            @Valid @RequestBody RoleRequest request,
            Principal actor) {
        return ResponseEntity.ok(
                members.changeRole(Long.parseLong(actor.getName()), id, request.role()));
    }

    // 활성·정지 상태를 변경한다.
    // 정지할 때 담당 배정을 종료하고 기존 세션을 폐기한다.
    @PatchMapping("/{id}/status")
    public ResponseEntity<AdminMemberResponse> changeStatus(
            @PathVariable @Positive long id,
            @Valid @RequestBody StatusRequest request,
            Principal actor) {
        return ResponseEntity.ok(
                members.changeStatus(Long.parseLong(actor.getName()), id, request.status()));
    }

    public record ManagerProfile(
            @NotBlank @Size(max = 50) String name, @NotBlank @Size(max = 20) String phoneNumber) {}

    public record RoleRequest(@NotNull AdminRole role) {}

    public record StatusRequest(@NotNull MemberStatus status) {}
}
