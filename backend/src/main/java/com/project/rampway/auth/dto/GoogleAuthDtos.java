package com.project.rampway.auth.dto;

import com.project.rampway.members.dto.MemberDtos;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Google 로그인, 추가 정보 가입, 기존 계정 연결 요청과 응답이다.
public final class GoogleAuthDtos {
    private GoogleAuthDtos() {}

    // Google Identity Services에서 받은 서명된 ID 토큰이다.
    public record Login(@NotBlank @Size(max = 8192) String idToken) {}

    // 기존 가입 필드를 사용하되 RampWay 이메일 인증 토큰은 요구하지 않는다.
    public record Signup(@NotBlank @Size(max = 8192) String idToken,
                         @NotNull @Valid MemberDtos.Signup profile) {}

    // 로그인된 회원이 현재 비밀번호로 연결 요청을 본인 확인한다.
    public record Link(@NotBlank @Size(max = 8192) String idToken,
                       @NotBlank @Size(max = 72) String currentPassword) {}

    // 연결 완료, 기존 계정 연결 필요, 추가 정보 가입 필요 상태를 구분한다.
    public enum NextStep { LOGIN, LINK, SIGNUP }
    public record Result(NextStep nextStep, String email, String name, AuthDtos.Tokens tokens) {}
}
