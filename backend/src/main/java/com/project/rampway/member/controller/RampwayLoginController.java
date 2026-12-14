package com.project.rampway.member.controller;

import com.project.rampway.access.service.AdminScopeService;
import com.project.rampway.access.service.AdminScopeService.Scope;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.dto.RampwayLoginRequest;
import com.project.rampway.member.dto.RampwayLoginResponse;
import com.project.rampway.member.service.RampwayLoginService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 일반 로그인과 현재 Bearer 세션 확인 API를 제공합니다. */
@RestController
@RequestMapping("/api/auth")
public class RampwayLoginController {

    private final RampwayLoginService loginService;
    private final AdminScopeService scopes;

    public RampwayLoginController(RampwayLoginService loginService, AdminScopeService scopes) {
        this.loginService = loginService;
        this.scopes = scopes;
    }

    /** 현재 토큰의 역할과 활성 담당 범위를 조회합니다. */
    @GetMapping("/session")
    public ResponseEntity<SessionResponse> session(Authentication authentication) {
        String role = authentication.getAuthorities().iterator().next().getAuthority().substring("ROLE_".length());
        long memberId = Long.parseLong(authentication.getName());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new SessionResponse(memberId, role, scopes.read(memberId, MemberRole.valueOf(role))));
    }

    public record SessionResponse(long memberId, String role, Scope scope) {}

    /** 비밀번호를 검증하고 액세스 토큰과 관리자 담당 범위를 반환합니다. */
    @PostMapping("/login")
    @ApiResponse(responseCode = "200", description = "로그인 성공",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = RampwayLoginResponse.class)))
    @ApiResponse(responseCode = "400", description = "입력 오류",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = AuthProblemDetail.class)))
    @ApiResponse(responseCode = "401", description = "인증 실패",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = AuthProblemDetail.class)))
    public ResponseEntity<RampwayLoginResponse> login(@Valid @RequestBody RampwayLoginRequest request) {
        RampwayLoginResponse result = loginService.login(request)
                .orElseThrow(() -> new BadCredentialsException("Invalid Rampway credentials"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }
}
