package com.project.rampway.security;

// DB의 회원 역할 코드를 정의하고 관리자 로그인에 사용할 수 있는 역할을 구분한다.
public enum AdminRole {
    USER,
    FIELD_MANAGER,
    VESSEL_MANAGER,
    ADMIN,
    SUPER_ADMIN;

    // 관리자 API가 사용하는 역할 값을 공용 회원 엔티티에 전달한다.
    public Role toMemberRole() {
        return Role.valueOf(name());
    }

    public static AdminRole fromMemberRole(Role role) {
        return valueOf(role.name());
    }

    // USER는 공유 DB의 회원 분류로만 유지하며 관리자 로그인 대상으로 사용하지 않습니다.
    public boolean isAdministrator() {
        return this == FIELD_MANAGER
                || this == VESSEL_MANAGER
                || this == ADMIN
                || this == SUPER_ADMIN;
    }
}
