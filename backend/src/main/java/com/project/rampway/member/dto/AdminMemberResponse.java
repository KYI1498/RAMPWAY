package com.project.rampway.member.dto;

import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.domain.RampwayMember;

/** 관리자 회원 목록과 계정 변경 결과에 필요한 필드를 반환합니다. */
public record AdminMemberResponse(long id, String loginId, String name, String email, String phoneNumber,
                                  MemberRole role, MemberStatus status) {
    public static AdminMemberResponse from(RampwayMember member) {
        return new AdminMemberResponse(member.getId(), member.getLoginId(), member.getName(), member.getEmail(), member.getTel(),
                member.getRole(), member.getStatus());
    }
}
