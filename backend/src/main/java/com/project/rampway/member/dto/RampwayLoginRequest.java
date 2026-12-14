package com.project.rampway.member.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 일반 로그인에 필요한 아이디와 비밀번호를 검증합니다. */
public record RampwayLoginRequest(
        @NotBlank @Size(max = 20) String loginId,
        @NotBlank @Size(max = 30) String password
) {
}
