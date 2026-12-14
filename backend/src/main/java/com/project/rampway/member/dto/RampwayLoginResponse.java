package com.project.rampway.member.dto;

import com.project.rampway.access.service.AdminScopeService.Scope;
import com.project.rampway.member.domain.MemberRole;

/** 로그인 성공 시 액세스 토큰, 역할 및 현재 담당 범위를 반환합니다. */
public record RampwayLoginResponse(String accessToken, String tokenType, long expiresIn, MemberRole role, Scope scope) {
}
