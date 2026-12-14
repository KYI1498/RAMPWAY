package com.project.rampway.member.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** 회원가입에 필요한 계정 정보와 약관 동의 필드를 검증합니다. */
public record SignupRequest(
        @NotBlank @Size(min = 4, max = 20) String loginId,
        @NotBlank @Size(min = 4, max = 30)
        @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*[0-9])(?=.*[!@#$%^&*])[A-Za-z0-9!@#$%^&*]+$")
        String password,
        @NotBlank @Size(max = 30) String passwordCheck,
        @NotBlank @Size(max = 50) String name,
        @NotBlank @Email @Size(max = 100) String email,
        @NotBlank @Size(max = 20) String tel,
        @NotNull(message = "이용약관에 동의해 주세요.") @AssertTrue(message = "이용약관에 동의해 주세요.")
        Boolean termsAgreed,
        @NotNull(message = "개인정보 수집 및 이용에 동의해 주세요.") @AssertTrue(message = "개인정보 수집 및 이용에 동의해 주세요.")
        Boolean privacyAgreed,
        @NotBlank @Size(max = 50) String termsVersion,
        @NotBlank @Size(max = 50) String privacyVersion
) {
}
