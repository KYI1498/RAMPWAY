package com.project.rampway.auth.admin.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 관리자 인증 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record AdminLoginRequest(
        @NotBlank @Size(max = 20) String loginId, @NotBlank @Size(max = 30) String password) {}
