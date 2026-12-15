package com.project.rampway.member.controller;

import com.project.rampway.member.dto.MemberResponse;
import com.project.rampway.member.dto.SignupRequest;
import com.project.rampway.member.service.RampwayMemberService;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 회원가입 요청을 검증하고 생성된 회원 정보를 반환합니다. */
@RestController
@RequestMapping("/api/auth")
public class RampwayMemberRestController {

    private final RampwayMemberService memberService;

    public RampwayMemberRestController(RampwayMemberService memberService) {
        this.memberService = memberService;
    }

    /** 약관 동의와 회원 입력을 검증해 새 계정을 등록합니다. */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    @ApiResponse(responseCode = "201", description = "회원 가입 완료",
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = MemberResponse.class)))
    @ApiResponse(responseCode = "400", description = "입력 또는 비밀번호 확인 오류",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = AuthProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "아이디 또는 이메일 중복",
            content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                    schema = @Schema(implementation = AuthProblemDetail.class)))
    public MemberResponse register(@Valid @RequestBody SignupRequest request) {
        return memberService.register(request);
    }
}
