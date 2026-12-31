package com.project.rampway.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// 계정 복구 화면에서 전달하는 JSON 계약이다.
public final class RecoveryDtos {
    private RecoveryDtos() {}

    // 요청 일치 여부와 관계없이 같은 접수 응답을 반환한다.
    public record Accepted(boolean accepted) {}

    // 이름과 가입 이메일이 일치하는 회원의 아이디 메일을 요청한다.
    public record FindLogin(@NotBlank @Size(max = 50) String name,
                            @NotBlank @Email @Size(max = 255) String email) {}

    // 아이디와 가입 이메일이 일치하는 회원의 재설정 링크를 요청한다.
    public record RequestReset(@NotBlank @Size(max = 50) String loginId,
                               @NotBlank @Email @Size(max = 255) String email) {}

    // 메일에서 받은 일회 토큰과 새 비밀번호를 제출한다.
    public record Reset(@NotBlank @Size(max = 2048) String token,
                        @NotBlank @Size(min = 8, max = 72) String newPassword) {}
}
