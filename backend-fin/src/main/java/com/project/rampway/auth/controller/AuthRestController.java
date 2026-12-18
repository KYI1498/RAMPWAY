package com.project.rampway.auth.controller;

import com.project.rampway.auth.admin.dto.AdminLoginRequest;
import com.project.rampway.auth.admin.service.AdminAuthenticationService;
import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.auth.service.MemberSessions;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthRestController {

    private final MemberSessions members;
    private final GuestSessions guests;
    private final MemberRepository repository;
    private final AdminAuthenticationService adminAuthentication;

    public AuthRestController(
            MemberSessions members,
            GuestSessions guests,
            MemberRepository repository,
            AdminAuthenticationService adminAuthentication
    ) {
        this.members = members;
        this.guests = guests;
        this.repository = repository;
        this.adminAuthentication = adminAuthentication;
    }

    // 아이디 사용 가능 여부를 조회한다.
    @GetMapping("/availability")
    public Map<String, Boolean> availability(
            @RequestParam @NotBlank @Size(max = 50) String loginId
    ) {
        return Map.of(
                "available",
                !repository.existsByLoginIdIgnoreCase(loginId.strip())
        );
    }

    // 일반 회원가입 이메일 인증번호를 발송한다.
    @PostMapping("/email-verify")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse startSignupEmail(
            @Valid @RequestBody AuthDtos.SignupEmail request
    ) {
        return guests.startSignup(request.email());
    }

    // 회원가입 이메일 인증번호를 검증한다.
    @PostMapping("/email-verify/confirm")
    public AuthDtos.SignupProof verifySignupEmail(
            @Valid @RequestBody AuthDtos.Verify request
    ) {
        return guests.verifySignup(request);
    }

    // 회원 및 필수 약관 동의 이력을 등록한다.
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthDtos.MemberInfo signup(
            @Valid @RequestBody MemberDtos.Signup request
    ) {
        return members.signup(request);
    }

    // DB에 등록된 계정 권한에 따라 일반 회원과 관리자 인증을 구분한다.
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody AuthDtos.Login request
    ) {
        String loginId = request.loginId().strip();

        Role role = repository.findByLoginIdIgnoreCase(loginId)
                .map(member -> member.getRole())
                .orElse(null);

        // 관리자 계정은 관리자 인증 서비스를 사용한다.
        if (role == Role.ADMIN
                || role == Role.FIELD_MANAGER
                || role == Role.VESSEL_MANAGER
                || role == Role.SUPER_ADMIN) {

            var result = adminAuthentication.login(
                    new AdminLoginRequest(
                            loginId,
                            request.password()
                    )
            ).orElseThrow(ApiException::unauthorized);

            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(result);
        }

        // 일반 회원은 기존 회원 인증 서비스를 사용한다.
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(members.login(request));
    }

    // 일반 회원의 리프레시 토큰을 갱신한다.
    @PostMapping("/refresh")
    public AuthDtos.Tokens refresh(
            @Valid @RequestBody AuthDtos.Refresh request
    ) {
        return members.refresh(request.refreshToken());
    }

    // 일반 회원 세션을 폐기한다.
    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(
            @Valid @RequestBody AuthDtos.Refresh request
    ) {
        members.logout(request.refreshToken());
    }

    // 비회원 이메일 인증을 시작한다.
    @PostMapping("/guest/challenges")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse start(
            @Valid @RequestBody AuthDtos.ChallengeRequest request
    ) {
        return guests.start(request);
    }

    // 비회원 인증번호를 검증하고 토큰을 발급한다.
    @PostMapping("/guest/challenges/verify")
    public AuthDtos.GuestToken verify(
            @Valid @RequestBody AuthDtos.Verify request
    ) {
        return guests.verify(request);
    }

    // 비회원 인증번호를 재발송한다.
    @PostMapping("/guest/challenges/resend")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public AuthDtos.ChallengeResponse resend(
            @Valid @RequestBody AuthDtos.ChallengeId request
    ) {
        return guests.resend(request.challengeId());
    }

    // 현재 비회원 인증 세션을 조회한다.
    @GetMapping("/guest/session")
    public AuthDtos.GuestSession guestSession(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        return guests.current(principal);
    }

    // 현재 비회원 인증 세션을 폐기한다.
    @DeleteMapping("/guest/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void endGuestSession(
            @AuthenticationPrincipal SessionPrincipal principal
    ) {
        guests.revoke(principal);
    }
}