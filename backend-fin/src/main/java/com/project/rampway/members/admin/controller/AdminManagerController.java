package com.project.rampway.members.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.members.admin.entity.MemberStatus;
import com.project.rampway.members.admin.dto.AdminMemberResponse;
import com.project.rampway.members.admin.dto.ManagerRequest;
import com.project.rampway.members.admin.service.AdminMemberService;
import com.project.rampway.security.AdminRole;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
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
@RequestMapping("/api/admin")
public class AdminManagerController {
    private final AdminMemberService members;

    public AdminManagerController(AdminMemberService members) {
        this.members = members;
    }

    // 일반 회원을 제외한 관리자 계정 목록을 조회한다.
    @GetMapping("/managers")
    public ResponseEntity<AdminPage<AdminMemberResponse>> managers(
            @RequestParam(required = false) AdminRole role,
            @RequestParam(required = false) MemberStatus status,
            @RequestParam(defaultValue = "") @Size(max = 255) String keyword,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(
                AdminPage.from(
                        members.managers(
                                role,
                                status,
                                keyword,
                                PageRequest.of(page, size, Sort.by("id").descending()))));
    }

    // 관리 대상 관리자 계정의 상세를 조회한다.
    @GetMapping("/managers/{id}")
    public ResponseEntity<AdminMemberResponse> manager(@PathVariable @Positive long id) {
        return noStore(members.manager(id));
    }

    // 최고 관리자가 허용된 현장·선박 관리자 계정을 생성하고 비밀번호를 해시한다.
    // 일반 회원가입 API가 아니다.
    @PostMapping("/managers")
    public ResponseEntity<AdminMemberResponse> register(
            @Valid @RequestBody ManagerRequest body, Principal actor) {
        return ResponseEntity.status(201)
                .cacheControl(CacheControl.noStore())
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
}
