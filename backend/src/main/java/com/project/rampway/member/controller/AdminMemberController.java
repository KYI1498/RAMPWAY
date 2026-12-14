package com.project.rampway.member.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.dto.AdminMemberResponse;
import com.project.rampway.member.service.AdminMemberService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.PostMapping;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 회원 조회와 최고관리자의 계정·역할·상태 변경 API를 제공합니다. */
@RestController
@RequestMapping("/api/admin/members")
public class AdminMemberController {
    private final AdminMemberService members;

    public AdminMemberController(AdminMemberService members) {
        this.members = members;
    }

    /** 사이트 관리자는 일반 회원을, 최고 관리자는 전체 역할을 조건에 따라 조회합니다. */
    @GetMapping
    public ResponseEntity<AdminPage<AdminMemberResponse>> list(
            @RequestParam(required = false) MemberRole role, @RequestParam(required = false) MemberStatus status,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Authentication actor) {
        if (actor.getAuthorities().stream().anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            if (role != null && role != MemberRole.USER) {
                throw new AccessDeniedException("일반 회원만 조회할 수 있습니다.");
            }
            role = MemberRole.USER;
        }
        var result = members.list(role, status, keyword, PageRequest.of(page, size, Sort.by("id").descending()));
        return ResponseEntity.ok(AdminPage.from(result));
    }

    /** 운영 관리자 계정을 등록합니다. */
    @PostMapping
    public ResponseEntity<AdminMemberResponse> createManager(@Valid @RequestBody ManagerRequest body, Principal actor) {
        return ResponseEntity.status(201).body(members.createManager(Long.parseLong(actor.getName()), body.loginId(),
                body.email(), body.name(), body.phoneNumber(), body.role()));
    }

    /** 수정 가능한 관리자 계정의 연락처 정보를 변경합니다. */
    @PatchMapping("/{id}/profile")
    public ResponseEntity<AdminMemberResponse> updateManager(@PathVariable @Positive long id,
            @Valid @RequestBody ManagerProfile body, Principal actor) {
        return ResponseEntity.ok(members.updateManagerProfile(Long.parseLong(actor.getName()), id, body.name(), body.phoneNumber()));
    }

    /** 회원 역할을 변경하고 기존 운영 배정을 정리합니다. */
    @PatchMapping("/{id}/role")
    public ResponseEntity<AdminMemberResponse> changeRole(@PathVariable @Positive long id,
                                                          @Valid @RequestBody RoleRequest request, Principal actor) {
        return ResponseEntity.ok(members.changeRole(Long.parseLong(actor.getName()), id, request.role()));
    }

    /** 계정 상태 변경과 필요한 배정 종료를 기록합니다. */
    @PatchMapping("/{id}/status")
    public ResponseEntity<AdminMemberResponse> changeStatus(@PathVariable @Positive long id,
                                                            @Valid @RequestBody StatusRequest request, Principal actor) {
        return ResponseEntity.ok(members.changeStatus(Long.parseLong(actor.getName()), id, request.status()));
    }

    public record ManagerRequest(@NotBlank @Size(max = 50) String loginId, @NotBlank @Email @Size(max = 100) String email,
            @NotBlank @Size(max = 50) String name, @NotBlank @Size(max = 20) String phoneNumber, @NotNull MemberRole role) {}
    public record ManagerProfile(@NotBlank @Size(max = 50) String name, @NotBlank @Size(max = 20) String phoneNumber) {}
    public record RoleRequest(@NotNull MemberRole role) {}
    public record StatusRequest(@NotNull MemberStatus status) {}
}
