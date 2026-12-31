package com.project.rampway.security;

// 요청마다 검증된 회원 또는 비회원 세션의 권한 정보다.
public record SessionPrincipal(
        Long memberId, Long sessionId, Role role, String guestPurpose, String email, Long reservationId
) {
    // 비회원 토큰은 예약 생성과 기존 예약 관리를 구분한다.
    public boolean canManage(Long targetReservationId) {
        return role == Role.GUEST && "MANAGE".equals(guestPurpose)
                && reservationId != null && reservationId.equals(targetReservationId);
    }
}
