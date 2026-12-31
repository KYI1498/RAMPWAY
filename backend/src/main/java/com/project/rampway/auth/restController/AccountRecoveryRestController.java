package com.project.rampway.auth.restController;

import com.project.rampway.auth.dto.RecoveryDtos;
import com.project.rampway.auth.service.AccountRecovery;
import com.project.rampway.members.dto.MemberDtos;
import com.project.rampway.security.SessionPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

// 공개 계정 복구와 인증 회원의 비밀번호 변경을 연결한다.
@RestController
public class AccountRecoveryRestController {
    private final AccountRecovery recovery;
    private final RecoveryRequestLimit limit;

    public AccountRecoveryRestController(AccountRecovery recovery, RecoveryRequestLimit limit) {
        this.recovery = recovery;
        this.limit = limit;
    }

    // 계정 일치 여부와 관계없이 동일한 202 응답을 반환한다.
    @PostMapping("/api/auth/recovery/login-id")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RecoveryDtos.Accepted findLogin(@Valid @RequestBody RecoveryDtos.FindLogin request, HttpServletRequest http) {
        limit.check(http.getRemoteAddr());
        recovery.findLogin(request);
        return new RecoveryDtos.Accepted(true);
    }

    // 계정 일치 여부와 관계없이 재설정 요청을 동일하게 응답한다.
    @PostMapping("/api/auth/recovery/password")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public RecoveryDtos.Accepted requestReset(@Valid @RequestBody RecoveryDtos.RequestReset request, HttpServletRequest http) {
        limit.check(http.getRemoteAddr());
        recovery.requestReset(request);
        return new RecoveryDtos.Accepted(true);
    }

    // 유효한 메일 토큰만 기존 비밀번호를 교체할 수 있다.
    @PostMapping("/api/auth/recovery/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reset(@Valid @RequestBody RecoveryDtos.Reset request) {
        recovery.reset(request);
    }

    // 인증된 본인 계정의 비밀번호를 변경한다.
    @PatchMapping("/api/members/me/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@AuthenticationPrincipal SessionPrincipal principal,
                               @Valid @RequestBody MemberDtos.PasswordPatch request) {
        recovery.changePassword(principal, request);
    }
}
