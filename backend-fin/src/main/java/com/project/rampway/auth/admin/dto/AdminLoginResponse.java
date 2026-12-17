package com.project.rampway.auth.admin.dto;

import com.project.rampway.members.admin.service.AdminScopeService.Scope;
import com.project.rampway.security.AdminRole;

// 관리자 인증 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record AdminLoginResponse(
        String accessToken, String tokenType, long expiresIn, AdminRole role, Scope scope) {}
