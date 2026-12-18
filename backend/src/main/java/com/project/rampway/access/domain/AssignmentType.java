package com.project.rampway.access.domain;

import com.project.rampway.member.domain.MemberRole;

/** 선박 및 운항편별 기항지 배정에 필요한 관리자 역할을 정의합니다. */
public enum AssignmentType {
    VESSEL("vessel_assignments", "vessels", "vessel_id", MemberRole.VESSEL_MANAGER),
    STOP("stop_assignments", "voyage_stops", "voyage_stop_id", MemberRole.FIELD_MANAGER);

    public final String table;
    public final String targetTable;
    public final String targetColumn;
    public final MemberRole role;

    AssignmentType(String table, String targetTable, String targetColumn, MemberRole role) {
        this.table = table;
        this.targetTable = targetTable;
        this.targetColumn = targetColumn;
        this.role = role;
    }

    public String assignedAction() {
        return name() + "_ASSIGNED";
    }

    public String unassignedAction() {
        return name() + "_UNASSIGNED";
    }
}
