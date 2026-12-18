package com.project.rampway.access.service;

import com.project.rampway.access.domain.AssignmentType;
import com.project.rampway.access.dto.AccessAuditResponse;
import com.project.rampway.access.dto.AssignmentResponse;
import com.project.rampway.access.repository.AccessRepository;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.NOT_FOUND;

/** 관리자 배정 대상의 역할을 확인하고 배정 변경 이력을 기록합니다. */
@Service
@Transactional(readOnly = true)
public class AssignmentService {
    private final AccessRepository access;
    private final RampwayMemberRepository members;
    private final AdminNotifications notifications;

    public AssignmentService(AccessRepository access, RampwayMemberRepository members, AdminNotifications notifications) {
        this.access = access;
        this.members = members;
        this.notifications = notifications;
    }

    public Page<AssignmentResponse> list(AssignmentType type, Long memberId, Long targetId, Long voyageId,
                                         Boolean active, Pageable page) {
        return access.assignments(type, memberId, targetId, voyageId, active, page);
    }

    public Page<AccessAuditResponse> audits(Long memberId, String action, Pageable page) {
        return access.audits(memberId, action, page);
    }

    /** 대상 회원을 잠근 뒤 역할과 활성 상태를 확인하고 배정·감사 기록을 함께 저장합니다. */
    @Transactional
    public AssignmentResponse assign(AssignmentType type, long actor, long memberId, long targetId) {
        var member = members.findByIdForUpdate(memberId).orElseThrow(() -> missing("MEMBER_NOT_FOUND", "Member"));
        if (member.getStatus() != MemberStatus.ACTIVE || member.getRole() != type.role) {
            throw new AdminRequestException(CONFLICT, "INVALID_ASSIGNEE",
                    "The member must be active and have the required manager role.");
        }
        if (!access.targetExists(type, targetId)) {
            throw missing("ASSIGNMENT_TARGET_NOT_FOUND", "Assignment target");
        }
        long id = access.assign(type, memberId, targetId, actor)
                .orElseThrow(() -> new AdminRequestException(CONFLICT, "DUPLICATE_ASSIGNMENT",
                        "An active assignment already exists."));
        var result = find(type, id);
        access.audit(actor, memberId, type.assignedAction(), Map.of(), result);
        notifications.send(type == AssignmentType.VESSEL ? AdminNotifications.Event.VESSEL_ASSIGNED
                : AdminNotifications.Event.STOP_ASSIGNED, targetId, memberId);
        return result;
    }

    /** 대상 회원을 잠가 역할 변경과 배정 종료가 동시에 처리되지 않도록 합니다. */
    @Transactional
    public void end(AssignmentType type, long actor, long id) {
        long memberId = find(type, id).memberId();
        members.findByIdForUpdate(memberId).orElseThrow(() -> missing("MEMBER_NOT_FOUND", "Member"));
        var before = find(type, id);
        if (before.endedAt() == null) {
            access.end(type, id);
            access.audit(actor, memberId, type.unassignedAction(), before, find(type, id));
        }
    }

    private AssignmentResponse find(AssignmentType type, long id) {
        return access.assignment(type, id).orElseThrow(() -> missing("ASSIGNMENT_NOT_FOUND", "Assignment"));
    }

    private static AdminRequestException missing(String code, String resource) {
        return new AdminRequestException(NOT_FOUND, code, resource + " was not found.");
    }
}
