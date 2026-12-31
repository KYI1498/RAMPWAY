package com.project.rampway.security;

// DB 회원 역할과 비회원 토큰 전용 역할을 구분한다.
public enum Role {
    USER, FIELD_MANAGER, VESSEL_MANAGER, ADMIN, SUPER_ADMIN, GUEST
}
