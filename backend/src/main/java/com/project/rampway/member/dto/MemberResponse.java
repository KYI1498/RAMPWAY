package com.project.rampway.member.dto;

import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;

import java.time.LocalDateTime;

/** 회원가입 성공 후 프런트엔드에 전달할 회원 정보를 정의합니다. */
public record MemberResponse(Long id, String loginId, String name, String email, String tel,
                             LocalDateTime createdAt, MemberStatus status, MemberRole role) {

    public static MemberResponse from(RampwayMember member) {
        return new MemberResponse(member.getId(), member.getLoginId(), member.getName(),
                member.getEmail(), member.getTel(), member.getCreatedAt(), member.getStatus(), member.getRole());
    }
}
