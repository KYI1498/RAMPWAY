package com.project.rampway.members.admin.entity;

import com.project.rampway.security.AdminRole;

// 회원·관리자 계정 처리에서 사용할 상태·작업 구분을 정의한다.
public enum AssignmentType {
    VESSEL("vessel_assignments", "vessels", "vessel_id", AdminRole.VESSEL_MANAGER),
    STOP("stop_assignments", "voyage_stops", "voyage_stop_id", AdminRole.FIELD_MANAGER);

    public final String table;
    public final String targetTable;
    public final String targetColumn;
    public final AdminRole role;

    AssignmentType(String table, String targetTable, String targetColumn, AdminRole role) {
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
