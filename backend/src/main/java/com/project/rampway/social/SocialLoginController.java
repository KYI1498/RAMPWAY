package com.project.rampway.social;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.security.Principal;

/** 소셜 계정 연결을 시작하고 로그인 티켓을 액세스 토큰으로 교환합니다. */
@RestController
@RequestMapping("/api/auth/social")
class SocialLoginController {

    private final SocialLoginService login;

    SocialLoginController(SocialLoginService login) {
        this.login = login;
    }

    /** 비밀번호를 재확인하고 외부 계정 연결을 시작할 인증 URL을 반환합니다. */
    @PostMapping("/link")
    ResponseEntity<LinkResponse> link(@Valid @RequestBody LinkRequest body, Principal principal,
                                      HttpServletRequest request) {
        var provider = SocialProvider.parse(body.provider());
        Long memberId = Long.valueOf(principal.getName());
        if (!login.confirmsPassword(memberId, body.password())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "비밀번호를 확인해 주세요.");
        }
        String ticket = SocialLoginSession.startLink(request.getSession(), memberId, provider);
        String url = SocialAuthorizationRequests.START + "/" + provider.registrationId() + "?link=" + ticket;
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new LinkResponse(url));
    }

    /** 일회용 소셜 로그인 교환 티켓을 RampWay 액세스 토큰으로 바꿉니다. */
    @PostMapping("/exchange")
    ResponseEntity<?> exchange(@Valid @RequestBody ExchangeRequest body, HttpServletRequest request) {
        var token = SocialLoginSession.useLogin(request.getSession(false), body.ticket())
                .flatMap(login::issue)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(token);
    }

    record LinkRequest(@NotBlank @Pattern(regexp = "naver|google|kakao") String provider,
                       @NotBlank @Size(max = 30) String password) {
    }

    record LinkResponse(String authorizationUrl) {
    }

    record ExchangeRequest(@NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String ticket) {
    }
}
