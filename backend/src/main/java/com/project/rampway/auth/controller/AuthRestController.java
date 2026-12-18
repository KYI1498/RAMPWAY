package com.project.rampway.auth.controller;

import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 명세에 정의된 인증 경로만 서비스에 연결한다.
@RestController
@RequestMapping("/api/auth")
public class AuthRestController {
    private final MemberSessions members;
    private final GuestSessions guests;
    // 아이디 확인은 참고용이며 경쟁 요청의 중복은 DB 제약으로 막는다.
    private final MemberRepository repository;

    public AuthRestController(MemberSessions members, GuestSessions guests, MemberRepository repository) {
        this.members = members;
        this.guests = guests;
        this.repository = repository;
    }

    // 가입 화면이 확인 버튼을 통해 아이디 사용 가능 여부를 조회한다.
    @GetMapping("/availability")
    public java.util.Map<String, Boolean> availability(@RequestParam @NotBlank @Size(max = 50) String loginId) {
        return java.util.Map.of("available", !repository.existsByLoginIdIgnoreCase(loginId.strip()));
    }

    // 비소셜 가입에 사용할 이메일 인증 코드를 발송한다.
    @PostMapping("/email-verify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse startSignupEmail(@Valid @RequestBody AuthDtos.SignupEmail request) {
        return guests.startSignup(request.email());
    }

    // 일반 가입에 사용할 일회용 이메일 확인 토큰을 발급한다.
    @PostMapping("/email-verify/confirm")
    public AuthDtos.SignupProof verifySignupEmail(@Valid @RequestBody AuthDtos.Verify request) {
        return guests.verifySignup(request);
    }

    // 회원과 필수 약관 동의 이력을 등록한다.
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.MemberInfo signup(@Valid @RequestBody MemberDtos.Signup request) {
        return members.signup(request);
    }

    // 로그인 액세스·리프레시 토큰을 발급한다.
    @PostMapping("/login")
    public AuthDtos.Tokens login(@Valid @RequestBody AuthDtos.Login request) {
        return members.login(request);
    }

    // 리프레시 토큰을 회전하고 새 토큰 쌍을 응답한다.
    @PostMapping("/refresh")
    public AuthDtos.Tokens refresh(@Valid @RequestBody AuthDtos.Refresh request) {
        return members.refresh(request.refreshToken());
    }

    // 회원 세션을 폐기한다.
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody AuthDtos.Refresh request) {
        members.logout(request.refreshToken());
    }

    // 비회원 이메일 인증을 시작한다.
    @PostMapping("/guest/challenges")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse start(@Valid @RequestBody AuthDtos.ChallengeRequest request) {
        return guests.start(request);
    }

    // 요청한 인증번호를 검증하고 비회원 토큰을 발급한다.
    @PostMapping("/guest/challenges/verify")
    public AuthDtos.GuestToken verify(@Valid @RequestBody AuthDtos.Verify request) {
        return guests.verify(request);
    }

    // 이전 인증번호를 교체하고 다시 발송한다.
    @PostMapping("/guest/challenges/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse resend(@Valid @RequestBody AuthDtos.ChallengeId request) {
        return guests.resend(request.challengeId());
    }

    // 현재 토큰의 인증 목적과 예약 범위를 조회한다.
    @GetMapping("/guest/session")
    public AuthDtos.GuestSession guestSession(@AuthenticationPrincipal SessionPrincipal principal) {
        return guests.current(principal);
    }

    // 현재 비회원 토큰을 폐기한다.
    @DeleteMapping("/guest/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void endGuestSession(@AuthenticationPrincipal SessionPrincipal principal) {
        guests.revoke(principal);
    }
}
