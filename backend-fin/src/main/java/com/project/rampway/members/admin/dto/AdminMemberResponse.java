package com.project.rampway.members.admin.dto;

import com.project.rampway.members.admin.entity.MemberStatus;
import com.project.rampway.members.entity.Member;
import com.project.rampway.security.AdminRole;
import java.time.Instant;

// 회원·관리자 계정 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public record AdminMemberResponse(
        long id,
        String loginId,
        String name,
        String email,
        String phoneNumber,
        AdminRole role,
        MemberStatus status,
        Instant createdAt) {
    public static AdminMemberResponse from(Member member) {
        return new AdminMemberResponse(
                member.getId(),
                member.getLoginId(),
                member.getName(),
                member.getEmail(),
                member.getPhoneNumber(),
                AdminRole.fromMemberRole(member.getRole()),
                MemberStatus.valueOf(member.getStatus()),
                member.getCreatedAt());
    }
}
