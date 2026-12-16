package com.project.rampway.members.controller;

import com.project.rampway.members.dto.ResidentVerificationDtos;
import com.project.rampway.members.service.ResidentVerificationService;
import com.project.rampway.security.SessionPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 마이페이지에서 본인의 도서민 인증 신청과 승인 자격을 확인한다.
@RestController
@RequestMapping("/api/members/me/resident-verification")
public class ResidentVerificationRestController {
    private final ResidentVerificationService service;
    private final com.project.rampway.members.service.ResidentEvidenceService evidence;

    public ResidentVerificationRestController(ResidentVerificationService service,
            com.project.rampway.members.service.ResidentEvidenceService evidence) {
        this.service = service;
        this.evidence = evidence;
    }

    @GetMapping
    public ResidentVerificationDtos.Status get(@AuthenticationPrincipal SessionPrincipal principal) {
        return service.get(principal.memberId());
    }

    // 신청 접수는 예약 우대 승인과 구분한다.
    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ResidentVerificationDtos.Status apply(@AuthenticationPrincipal SessionPrincipal principal,
                                                  @Valid @RequestBody ResidentVerificationDtos.Apply request) {
        return service.apply(principal.memberId(), request);
    }
    // 증빙은 로그인한 회원의 심사 중 신청에만 첨부한다.
    @PostMapping(value = "/{applicationId}/evidence", consumes = "multipart/form-data")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submitEvidence(@AuthenticationPrincipal SessionPrincipal principal,
            @org.springframework.web.bind.annotation.PathVariable java.util.UUID applicationId,
            @org.springframework.web.bind.annotation.RequestPart("file") org.springframework.web.multipart.MultipartFile file) {
        evidence.submit(principal.memberId(), applicationId, file);
    }
}
