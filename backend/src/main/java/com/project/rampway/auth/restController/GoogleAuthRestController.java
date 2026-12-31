package com.project.rampway.auth.restController;

import com.project.rampway.auth.dto.GoogleAuthDtos;
import com.project.rampway.auth.service.GoogleSessions;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// Google ID 토큰 기반 인증 API를 제공한다.
@RestController
@RequestMapping("/api/auth/google")
public class GoogleAuthRestController {
    private final GoogleSessions google;

    public GoogleAuthRestController(GoogleSessions google) {
        this.google = google;
    }

    // 연결 상태에 따라 로그인 또는 추가 입력 단계를 응답한다.
    @PostMapping
    public GoogleAuthDtos.Result login(@Valid @RequestBody GoogleAuthDtos.Login request) {
        return google.login(request.idToken());
    }

    // Google 가입 후 RampWay 토큰 쌍을 반환한다.
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public GoogleAuthDtos.Result signup(@Valid @RequestBody GoogleAuthDtos.Signup request) {
        return google.signup(request);
    }

    // 인증된 회원의 기존 계정에 Google을 연결한다.
    @PostMapping("/link")
    public GoogleAuthDtos.Result link(@AuthenticationPrincipal SessionPrincipal principal,
                                      @Valid @RequestBody GoogleAuthDtos.Link request) {
        return google.link(principal, request);
    }
}
