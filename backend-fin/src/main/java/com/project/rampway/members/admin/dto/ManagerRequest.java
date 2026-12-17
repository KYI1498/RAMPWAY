package com.project.rampway.members.admin.dto;

import com.project.rampway.security.AdminRole;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// 회원·관리자 계정 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record ManagerRequest(
        @NotBlank @Size(max = 50) String loginId,
        @NotBlank @Email @Size(max = 100) String email,
        @NotBlank @Size(max = 50) String name,
        @NotBlank @Size(max = 20) String phoneNumber,
        @NotBlank @Size(min = 10, max = 72) String password,
        @NotNull AdminRole role) {}
