package com.project.rampway.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import com.project.rampway.members.dto.MemberDtos.Consent;
import java.util.List;

// 브라우저 OAuth2 리다이렉트 계약이며 기존 Google ID 토큰 API와 별개다.
public final class SocialRedirectDtos {
    private SocialRedirectDtos() {}

    // URL 제공자 값은 이 목록으로 제한한다.
    public enum Provider {
        @JsonProperty("google") GOOGLE,
        @JsonProperty("naver") NAVER,
        @JsonProperty("kakao") KAKAO
    }

    // 제공자 콜백에서 code 또는 error 중 하나와 state를 받는다.
    public record Callback(@Size(max = 4096) String code, @Size(max = 512) String state,
                           @Size(max = 128) String error) {}

    // 프런트 복귀에는 처리 단계와 공개 오류 코드만 담는다.
    public enum NextStep { LOGIN, LINK, SIGNUP }
    public record Redirect(NextStep nextStep, String errorCode) {}

    // 기존 회원은 빈 본문 객체를 사용하고 신규 회원은 두 종류의 약관 동의를 보낸다.
    public record Finish(@Size(min = 2, max = 2) List<@NotNull @Valid Consent> consents) {}
    public record SessionResult(NextStep nextStep, AuthDtos.Tokens tokens) {}
}
