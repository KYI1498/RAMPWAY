package com.project.rampway.members.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.dto.ResidentVerificationDtos;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 로그인한 회원의 인증 신청을 저장하고 현재 승인 자격과 함께 조회한다.
@Service
@Transactional(readOnly = true)
public class ResidentVerificationService {
    private static final String MEMBER_STATUS = """
        select island_resident_application->>'applicationId' as application_id,
               (island_resident_application->>'portId')::bigint as application_port,
               island_resident_application->>'status' as application_status,
               (island_resident_application->>'submittedAt')::timestamptz as submitted_at,
               (island_resident_application->>'reviewedAt')::timestamptz as reviewed_at,
               island_resident_application->>'rejectionReason' as rejection_reason,
               (island_resident_application->>'evidenceSubmittedAt')::timestamptz as evidence_submitted_at,
               (island_resident_verification->>'portId')::bigint as approved_port,
               (island_resident_verification->>'validUntil')::date as valid_until,
               (island_resident_verification->>'verifiedAt')::timestamptz as verified_at,
               (island_resident_verification->>'validUntil')::date < (now() at time zone 'Asia/Seoul')::date as expired
        from members where id = ? and role = 'USER' and status = 'ACTIVE' and deleted_at is null
        """;

    private final JdbcTemplate jdbc;

    public ResidentVerificationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public ResidentVerificationDtos.Status get(Long memberId) {
        return read(memberId, false);
    }

    // 회원 행을 잠가 동시에 같은 신청을 보내도 진행 중 신청을 한 건만 유지한다.
    @Transactional
    public ResidentVerificationDtos.Status apply(Long memberId, ResidentVerificationDtos.Apply request) {
        var current = read(memberId, true);
        var pending = current.application();
        if (pending != null && "PENDING".equals(pending.status())) {
            if (pending.portId().equals(request.portId())) return current;
            throw new ApiException(ErrorCode.RESIDENT_APPLICATION_PENDING);
        }
        int updated = jdbc.update("""
            update members set island_resident_evidence = null, island_resident_application = jsonb_build_object(
                'applicationId', ?::uuid, 'portId', ?::bigint, 'status', 'PENDING', 'submittedAt', clock_timestamp())
            where id = ? and exists (select 1 from ports where id = ? and status = 'ACTIVE')
            """, UUID.randomUUID(), request.portId(), memberId, request.portId());
        if (updated == 0) {
            throw new ApiException(ErrorCode.INVALID_RESIDENT_PORT);
        }
        return read(memberId, false);
    }

    private ResidentVerificationDtos.Status read(Long memberId, boolean lock) {
        return jdbc.query(lock ? MEMBER_STATUS + " for update" : MEMBER_STATUS, (row, index) -> map(row), memberId)
                .stream().findFirst().orElseThrow(ApiException::unauthorized);
    }

    // 갱신 신청의 상태가 바뀌어도 만료 전인 기존 승인은 별도로 표시한다.
    private ResidentVerificationDtos.Status map(ResultSet row) throws SQLException {
        String id = row.getString("application_id");
        var application = id == null ? null : new ResidentVerificationDtos.Application(
                UUID.fromString(id), row.getLong("application_port"), row.getString("application_status"),
                instant(row.getTimestamp("submitted_at")), instant(row.getTimestamp("reviewed_at")),
                row.getString("rejection_reason"), instant(row.getTimestamp("evidence_submitted_at")));
        Long port = row.getObject("approved_port", Long.class);
        var eligibility = port == null ? null : new ResidentVerificationDtos.Eligibility(
                port, row.getObject("valid_until", LocalDate.class), instant(row.getTimestamp("verified_at")),
                row.getBoolean("expired") ? "EXPIRED" : "ACTIVE");
        return new ResidentVerificationDtos.Status(application, eligibility);
    }

    private Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
