package com.project.rampway.member.service;

import com.project.rampway.access.domain.AssignmentType;
import com.project.rampway.access.repository.AccessRepository;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.domain.RampwayMember;
import com.project.rampway.member.dto.AdminMemberResponse;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.FORBIDDEN;
import static org.springframework.http.HttpStatus.NOT_FOUND;

/** 최고관리자의 회원 계정 변경과 배정 종료를 감사 이력과 함께 처리합니다. */
@Service
@Transactional(readOnly = true)
public class AdminMemberService {
    private final RampwayMemberRepository members;
    private final AccessRepository access;
    private final PasswordEncoder passwords;

    public AdminMemberService(RampwayMemberRepository members, AccessRepository access,
                              PasswordEncoder passwords) {
        this.members = members;
        this.access = access;
        this.passwords = passwords;
    }

    public Page<AdminMemberResponse> list(MemberRole role, MemberStatus status, String keyword, Pageable page) {
        return members.search(role, status, searchPattern(keyword), page).map(AdminMemberResponse::from);
    }

    public Page<AdminMemberResponse> managers(MemberRole role, MemberStatus status, String keyword, Pageable page) {
        return members.searchManagers(role, status, searchPattern(keyword), page).map(AdminMemberResponse::from);
    }

    public AdminMemberResponse manager(long id) {
        return members.findById(id).filter(member -> member.getRole() != MemberRole.USER).map(AdminMemberResponse::from)
                .orElseThrow(() -> new AdminRequestException(NOT_FOUND, "MANAGER_NOT_FOUND", "관리자 계정을 찾을 수 없습니다."));
    }

    private String searchPattern(String keyword) {
        return "%" + keyword.strip().toLowerCase(Locale.ROOT).replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }

    @Transactional
    public AdminMemberResponse createManager(long actor, String loginId, String email, String name,
                                             String phone, MemberRole role) {
        if (!EnumSet.of(MemberRole.ADMIN, MemberRole.VESSEL_MANAGER, MemberRole.FIELD_MANAGER).contains(role)) {
            throw new AdminRequestException(BAD_REQUEST, "INVALID_ROLE", "사이트·현장·선박 관리자 역할을 선택해 주세요.");
        }
        String initialPasswordHash = passwords.encode(UUID.randomUUID().toString());
        var member = new RampwayMember(loginId.strip(), name.strip(), initialPasswordHash,
                email.strip().toLowerCase(Locale.ROOT), phone.strip());
        member.changeRole(role);
        members.saveAndFlush(member);
        access.audit(actor, member.getId(), "ROLE_CHANGED", Map.of(), Map.of("role", role, "provisioned", true));
        return AdminMemberResponse.from(member);
    }

    @Transactional
    public AdminMemberResponse updateManagerProfile(long actor, long id, String name, String phone) {
        var member = editableMember(id);
        if (member.getRole() == MemberRole.USER) {
            throw new AdminRequestException(CONFLICT, "MANAGER_REQUIRED", "관리자 계정만 수정할 수 있습니다.");
        }
        if (!name.strip().equals(member.getName()) || !phone.strip().equals(member.getTel())) {
            member.updateContact(name.strip(), phone.strip());
            access.audit(actor, id, "PROFILE_CHANGED", Map.of(), Map.of("contactUpdated", true));
        }
        return AdminMemberResponse.from(member);
    }

    @Transactional
    public AdminMemberResponse changeRole(long actor, long id, MemberRole role) {
        if (role == MemberRole.SUPER_ADMIN) {
            throw new AdminRequestException(BAD_REQUEST, "INVALID_ROLE", "최고 관리자 역할은 이 API에서 지정할 수 없습니다.");
        }
        var member = editableMember(id);
        if (member.getStatus() != MemberStatus.ACTIVE) {
            throw new AdminRequestException(CONFLICT, "INACTIVE_MEMBER", "Only active members can change roles.");
        }
        var previous = member.getRole();
        if (previous != role) {
            endAssignments(actor, id);
            member.changeRole(role);
            access.audit(actor, id, "ROLE_CHANGED", Map.of("role", previous), Map.of("role", role));
        }
        return AdminMemberResponse.from(member);
    }

    @Transactional
    public AdminMemberResponse changeStatus(long actor, long id, MemberStatus status) {
        if (status != MemberStatus.ACTIVE && status != MemberStatus.SUSPENDED) {
            throw new AdminRequestException(BAD_REQUEST, "INVALID_STATUS", "Choose ACTIVE or SUSPENDED.");
        }
        var member = editableMember(id);
        var previous = member.getStatus();
        if (previous != status) {
            if (status == MemberStatus.SUSPENDED) {
                endAssignments(actor, id);
            }
            member.changeStatus(status);
            access.audit(actor, id, "STATUS_CHANGED", Map.of("status", previous), Map.of("status", status));
        }
        return AdminMemberResponse.from(member);
    }

    private RampwayMember editableMember(long id) {
        var member = members.findByIdForUpdate(id).orElseThrow(() ->
                new AdminRequestException(NOT_FOUND, "MEMBER_NOT_FOUND", "Member was not found."));
        if (member.getRole() == MemberRole.SUPER_ADMIN) {
            throw new AdminRequestException(FORBIDDEN, "PROTECTED_MEMBER", "Super administrator accounts are protected.");
        }
        if (member.getStatus() == MemberStatus.WITHDRAWN) {
            throw new AdminRequestException(CONFLICT, "WITHDRAWN_MEMBER", "The member has withdrawn.");
        }
        return member;
    }

    private void endAssignments(long actor, long memberId) {
        for (var type : AssignmentType.values()) {
            for (long assignmentId : access.endForMember(type, memberId)) {
                var after = access.assignment(type, assignmentId).orElseThrow();
                access.audit(actor, memberId, type.unassignedAction(),
                        Map.of("id", assignmentId, "active", true), after);
            }
        }
    }
}
