package com.project.rampway.member.controller;

import com.project.rampway.member.service.AccountRecoveryService;
import com.project.rampway.member.service.RecoveryMailService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 아이디 찾기와 비밀번호 재설정 요청을 받습니다. */
@RestController
@RequestMapping("/api/auth/recovery")
public class AccountRecoveryController {

    private final AccountRecoveryService recovery;
    private final RecoveryMailService mail;

    public AccountRecoveryController(AccountRecoveryService recovery, RecoveryMailService mail) {
        this.recovery = recovery;
        this.mail = mail;
    }

    /** 등록 이메일로 아이디 확인 안내를 요청합니다. */
    @PostMapping("/login-id")
    public ResponseEntity<Void> requestLoginId(@Valid @RequestBody EmailRequest request) {
        mail.requestLoginId(request.email());
        return ResponseEntity.accepted().build();
    }

    /** 등록 이메일로 일회용 비밀번호 재설정 안내를 요청합니다. */
    @PostMapping("/password")
    public ResponseEntity<Void> requestPasswordReset(@Valid @RequestBody EmailRequest request) {
        mail.requestPasswordReset(request.email());
        return ResponseEntity.accepted().build();
    }

    /** 유효한 재설정 토큰으로 비밀번호를 바꾸고 기존 세션을 무효화합니다. */
    @PostMapping("/password/reset")
    public ResponseEntity<?> resetPassword(@Valid @RequestBody PasswordResetRequest request) {
        if (!recovery.resetPassword(request.token(), request.newPassword())) {
            return ResponseEntity.of(ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST,
                    "유효하지 않거나 만료된 비밀번호 재설정 토큰입니다.")).build();
        }
        return ResponseEntity.noContent().build();
    }

    public record EmailRequest(@NotBlank @Email @Size(max = 100) String email) {
        public EmailRequest {
            if (email != null) {
                email = email.strip();
            }
        }
    }

    public record PasswordResetRequest(
            @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String token,
            @NotBlank @Size(min = 4, max = 30)
            @Pattern(regexp = "^(?=.*[A-Za-z])(?=.*[0-9])(?=.*[!@#$%^&*])[A-Za-z0-9!@#$%^&*]+$")
            String newPassword
    ) {
    }
}
