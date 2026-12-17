package com.project.rampway.members.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.entity.MemberStatus;
import com.project.rampway.members.admin.dto.AdminMemberResponse;
import com.project.rampway.members.entity.Member;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.AdminRole;

import org.springframework.data.domain.*;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

// 회원 상태와 관리자 계정을 관리하고 역할 변경 시 배정·세션·감사 이력을 함께 정리한다.
@Service
@Transactional(readOnly = true)
public class AdminMemberService {
    private final MemberRepository members;
    private final com.project.rampway.auth.admin.service.LoginSessionService sessions;
    private final AssignmentService assignments;
    private final PasswordEncoder passwords;

    public AdminMemberService(
            MemberRepository members,
            AssignmentService assignments,
            PasswordEncoder passwords,
            com.project.rampway.auth.admin.service.LoginSessionService sessions) {
        this.members = members;
        this.assignments = assignments;
        this.passwords = passwords;
        this.sessions = sessions;
    }

    // 최고 관리자가 역할·상태·검색어로 전체 회원을 페이지 조회한다.
    public Page<AdminMemberResponse> list(
            AdminRole role, MemberStatus status, String keyword, Pageable page) {
        return members.search(role == null ? null : role.toMemberRole(), status == null ? null : status.name(), pattern(keyword), page)
                .map(AdminMemberResponse::from);
    }

    // 일반 회원을 제외한 관리자 계정 목록을 조회한다.
    public Page<AdminMemberResponse> managers(
            AdminRole role, MemberStatus status, String keyword, Pageable page) {
        Specification<Member> filter =
                (root, query, cb) ->
                        cb.and(
                                root.get("role")
                                        .in(
                                                AdminRole.FIELD_MANAGER.toMemberRole(),
                                                AdminRole.VESSEL_MANAGER.toMemberRole(),
                                                AdminRole.SUPER_ADMIN.toMemberRole()),
                                role == null ? cb.conjunction() : cb.equal(root.get("role"), role.toMemberRole()),
                                status == null
                                        ? cb.conjunction()
                                        : cb.equal(root.get("status"), status.name()),
                                cb.or(
                                        cb.like(
                                                cb.lower(root.get("loginId")),
                                                pattern(keyword),
                                                '!'),
                                        cb.like(cb.lower(root.get("name")), pattern(keyword), '!'),
                                        cb.like(
                                                cb.lower(root.get("email")),
                                                pattern(keyword),
                                                '!')));
        return members.findAll(filter, page).map(AdminMemberResponse::from);
    }

    // 관리 대상 관리자 계정의 상세를 조회한다.
    public AdminMemberResponse manager(long id) {
        return members.findById(id)
                .filter(m -> m.getRole() != AdminRole.USER.toMemberRole())
                .map(AdminMemberResponse::from)
                .orElseThrow(this::missing);
    }

    // 최고 관리자가 허용된 현장·선박 관리자 계정을 생성하고 비밀번호를 해시한다.
    // 일반 회원가입 API가 아니다.
    @Transactional
    public AdminMemberResponse createManager(
            long actor,
            String loginId,
            String email,
            String name,
            String phone,
            AdminRole role,
            String password) {
        if (role != AdminRole.FIELD_MANAGER && role != AdminRole.VESSEL_MANAGER) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "현장·선박 관리자 역할을 선택해 주세요.");
        }
        if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw error(HttpStatus.BAD_REQUEST, "PASSWORD_TOO_LONG", "비밀번호는 72바이트 이내로 입력해 주세요.");
        }
        var member = new Member(loginId.strip(), passwords.encode(password), name.strip(),
                email.strip().toLowerCase(Locale.ROOT), phone.strip(), null, null, null, null);
        member.changeManagedRole(role.toMemberRole());
        members.saveAndFlush(member);
        assignments.audit(actor, member.getId(), "ROLE_CHANGED", Map.of(), Map.of("role", role));
        return AdminMemberResponse.from(member);
    }

    // 관리 대상 관리자 계정의 이름·연락처를 변경한다.
    @Transactional
    public AdminMemberResponse updateManagerProfile(
            long actor, long id, String name, String phone) {
        var member = editable(id);
        if (member.getRole() == AdminRole.USER.toMemberRole())
            throw error(HttpStatus.CONFLICT, "MANAGER_REQUIRED", "관리자 계정만 수정할 수 있습니다.");
        member.updateProfile(name.strip(), phone.strip(), member.getBirthDate(), member.getGender());
        return AdminMemberResponse.from(member);
    }

    // 담당 배정을 먼저 종료·반영한 뒤 역할을 바꿔 FK 충돌을 방지한다.
    // 세션을 폐기하고 변경 전후 감사 이력을 저장한다.
    @Transactional
    public AdminMemberResponse changeRole(long actor, long id, AdminRole role) {
        if (role == AdminRole.SUPER_ADMIN || role == AdminRole.ADMIN) {
            throw error(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "일반·현장·선박 역할만 지정할 수 있습니다.");
        }
        var member = editable(id);
        if (!"ACTIVE".equals(member.getStatus()))
            throw error(HttpStatus.CONFLICT, "INACTIVE_MEMBER", "활성 회원만 역할을 변경할 수 있습니다.");
        if (member.getRole() != role.toMemberRole()) {
            var before = member.getRole();
            assignments.endForMember(actor, id);
            member.changeManagedRole(role.toMemberRole());
            sessions.revoke(member.getId());
            assignments.audit(
                    actor, id, "ROLE_CHANGED", Map.of("role", before), Map.of("role", role));
        }
        return AdminMemberResponse.from(member);
    }

    // 활성·정지 상태를 변경한다.
    // 정지할 때 담당 배정을 종료하고 기존 세션을 폐기한다.
    @Transactional
    public AdminMemberResponse changeStatus(long actor, long id, MemberStatus status) {
        if (status == MemberStatus.WITHDRAWN)
            throw error(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "활성 또는 정지 상태를 선택해 주세요.");
        var member = editable(id);
        if (!member.getStatus().equals(status.name())) {
            String before = member.getStatus();
            if (status == MemberStatus.SUSPENDED) assignments.endForMember(actor, id);
            member.changeManagedStatus(status.name());
            sessions.revoke(member.getId());
            assignments.audit(
                    actor,
                    id,
                    "STATUS_CHANGED",
                    Map.of("status", before),
                    Map.of("status", status));
        }
        return AdminMemberResponse.from(member);
    }

    private Member editable(long id) {
        var member = members.lockById(id).orElseThrow(this::missing);
        if (member.getRole() == AdminRole.SUPER_ADMIN.toMemberRole())
            throw error(HttpStatus.FORBIDDEN, "PROTECTED_MEMBER", "최고 관리자 계정은 보호됩니다.");
        if ("WITHDRAWN".equals(member.getStatus()))
            throw error(HttpStatus.CONFLICT, "WITHDRAWN_MEMBER", "탈퇴한 계정입니다.");
        return member;
    }

    private String pattern(String keyword) {
        return "%"
                + keyword.strip()
                        .toLowerCase(Locale.ROOT)
                        .replace("!", "!!")
                        .replace("%", "!%")
                        .replace("_", "!_")
                + "%";
    }

    private AdminRequestException missing() {
        return error(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다.");
    }

    private AdminRequestException error(HttpStatus status, String code, String detail) {
        return new AdminRequestException(status, code, detail);
    }
}
