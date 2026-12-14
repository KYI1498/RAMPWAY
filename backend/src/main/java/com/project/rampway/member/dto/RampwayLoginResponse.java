package com.project.rampway.member.dto;

/** 로그인 성공 시 액세스 토큰과 유효기간을 반환합니다. */
public record RampwayLoginResponse(String accessToken, String tokenType, long expiresIn) {
}
