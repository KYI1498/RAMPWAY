package com.project.rampway.members.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import com.project.rampway.security.Role;

// members 도메인의 공개 요청·응답 계약이다.
public final class MemberDtos {
    private MemberDtos() {}

    // 회원가입 시 필요한 입력과 동의 문서의 버전을 받는다.
    public record Signup(@NotBlank @Size(max = 50) String loginId,
                         @NotBlank @Size(min = 8, max = 72) String password,
                         @NotBlank @Size(max = 50) String name, @Past LocalDate birthDate,
                         @Size(max = 20) String gender, @NotBlank @Email @Size(max = 255) String email,
                         @JsonAlias("phone") @NotBlank @Size(max = 20) String phoneNumber,
                         @NotNull @Size(min = 2, max = 2) List<@NotNull @Valid Consent> consents,
                         @Size(max = 2048) String emailVerificationToken) {}

    // 약관 동의 유형과 버전을 기록한다.
    public record Consent(@NotNull ConsentType documentType, @NotBlank @Size(max = 50) String documentVersion) {}

    // SQL의 필수 약관 종류와 동일하게 제한한다.
    public enum ConsentType { TERMS, PRIVACY }

    // 내 정보 응답에는 비밀번호 해시를 노출하지 않는다.
    public record Profile(Long id, String loginId, String name, String email, String phone,
                          LocalDate birthDate, String gender, Role role, Instant emailVerifiedAt, boolean emailChangeAllowed) {}

    // 내 정보의 변경 가능한 필드만 받는다.
    public record ProfilePatch(@Size(max = 50) String name, @Email @Size(max = 255) String email,
                               @JsonAlias("phoneNumber") @Size(max = 20) String phone,
                               @Past LocalDate birthDate, @Size(max = 20) String gender) {}

    // 로그인 세션과 현재 비밀번호를 확인한 뒤 새 주소로 코드를 발송한다.
    public record EmailChange(@NotBlank @Email @Size(max = 255) String email,
                              @NotBlank @Size(max = 72) String currentPassword) {}

    // 이메일 변경을 완료한 뒤 화면에 보여줄 인증 주소와 시각이다.
    public record VerifiedEmail(String email, Instant emailVerifiedAt) {}

    // 현재 비밀번호와 변경할 비밀번호를 분리한다.
    public record PasswordPatch(@NotBlank @Size(max = 72) String currentPassword,
                                @NotBlank @Size(min = 8, max = 72) String newPassword) {}
}
