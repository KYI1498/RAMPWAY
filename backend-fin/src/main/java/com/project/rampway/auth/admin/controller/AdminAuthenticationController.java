package com.project.rampway.auth.admin.controller;

import com.project.rampway.auth.admin.dto.AdminLoginRequest;
import com.project.rampway.auth.admin.dto.AdminLoginResponse;
import com.project.rampway.auth.admin.service.AdminAuthenticationService;
import com.project.rampway.common.exception.AdminProblemDetail;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.members.admin.service.AdminScopeService.Scope;
import com.project.rampway.security.AdminRole;

import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

// 관리자 인증 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin/auth")
public class AdminAuthenticationController {

    private final AdminAuthenticationService loginService;
    private final AdminScopeService scopes;

    public AdminAuthenticationController(
            AdminAuthenticationService loginService, AdminScopeService scopes) {
        this.loginService = loginService;
        this.scopes = scopes;
    }

    // 현재 로그인한 관리자의 ID·역할·활성 담당 범위를 반환한다.
    // USER 세션 조회는 허용하지 않는다.
    @GetMapping("/session")
    public ResponseEntity<SessionResponse> session(Authentication authentication) {
        String role =
                authentication
                        .getAuthorities()
                        .iterator()
                        .next()
                        .getAuthority()
                        .substring("ROLE_".length());
        long memberId = Long.parseLong(authentication.getName());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        new SessionResponse(
                                memberId, role, scopes.read(memberId, AdminRole.valueOf(role))));
    }

    // 계정을 잠근 뒤 해당 관리자의 미폐기 세션을 모두 폐기한다.
    // 회원 탈퇴·비밀번호 변경은 수행하지 않는다.
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(Authentication actor) {
        loginService.logout(Long.parseLong(actor.getName()));
        return ResponseEntity.noContent().build();
    }

    public record SessionResponse(long memberId, String role, Scope scope) {}

    // 활성 관리자만 비밀번호를 검증하여 JWT와 담당 범위를 반환한다.
    // USER는 비밀번호가 일치해도 거절하며 토큰 해시만 DB에 저장한다.
    @PostMapping("/login")
    @ApiResponse(
            responseCode = "200",
            description = "로그인 성공",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AdminLoginResponse.class)))
    @ApiResponse(
            responseCode = "400",
            description = "입력 오류",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AdminProblemDetail.class)))
    @ApiResponse(
            responseCode = "401",
            description = "인증 실패",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = AdminProblemDetail.class)))
    public ResponseEntity<AdminLoginResponse> login(@Valid @RequestBody AdminLoginRequest request) {
        AdminLoginResponse result =
                loginService
                        .login(request)
                        .orElseThrow(
                                () -> new BadCredentialsException("Invalid Rampway credentials"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
