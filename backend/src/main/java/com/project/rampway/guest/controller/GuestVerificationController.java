package com.project.rampway.guest.controller;

import com.project.rampway.guest.dto.GuestVerificationDtos.Challenge;
import com.project.rampway.guest.dto.GuestVerificationDtos.ChallengeRequest;
import com.project.rampway.guest.dto.GuestVerificationDtos.SessionView;
import com.project.rampway.guest.dto.GuestVerificationDtos.Verification;
import com.project.rampway.guest.dto.GuestVerificationDtos.VerifyRequest;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.service.GuestVerificationService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** 비회원 이메일 인증번호 발송·검증 및 세션 확인·종료 API를 제공합니다. */
@RestController
class GuestVerificationController {
    private final GuestVerificationService service;

    GuestVerificationController(GuestVerificationService service) {
        this.service = service;
    }

    /** 비회원 예약 생성 또는 재조회를 위한 이메일 인증을 요청합니다. */
    @PostMapping({"/api/auth/guest/challenges", "/api/auth/guest/challenges/resend",
            "/api/guest/verification-challenges"})
    ResponseEntity<Challenge> request(
            @RequestBody ChallengeRequest body, HttpServletRequest request) {
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).body(
                service.request(body.purpose(), body.email(), body.reservationNumber(), request.getRemoteAddr()));
    }

    /** 기존 게스트 경로에서 이메일 인증번호를 검증합니다. */
    @PostMapping("/api/guest/verification-challenges/{challengeId}/verify")
    ResponseEntity<Verification> verify(
            @PathVariable("challengeId") UUID challengeId, @RequestBody VerifyRequest body,
            HttpServletRequest request) {
        if (!(body.code() instanceof String code)) {
            throw GuestVerificationException.invalidRequest();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                service.verify(challengeId, code, request.getRemoteAddr()));
    }

    /** 인증 요청 ID와 이메일 인증번호로 비회원 토큰을 발급합니다. */
    @PostMapping("/api/auth/guest/challenges/verify")
    ResponseEntity<Verification> verify(@RequestBody VerifyRequest body, HttpServletRequest request) {
        return verify(body.challengeId(), body, request);
    }

    /** 현재 비회원 토큰의 목적과 예약 연결 상태를 조회합니다. */
    @GetMapping("/api/auth/guest/session")
    ResponseEntity<SessionView> session(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.currentSession(auth));
    }

    /** 현재 비회원 토큰을 폐기합니다. */
    @DeleteMapping("/api/auth/guest/session")
    ResponseEntity<Void> endSession(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth) {
        service.endSession(auth);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }
}
