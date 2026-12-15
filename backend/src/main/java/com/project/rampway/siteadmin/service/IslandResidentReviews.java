package com.project.rampway.siteadmin.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.Objects;

/** 회원의 도서민 인증 신청을 조회하고 기존 심사 DB 함수에 결정을 전달합니다. */
@Service
public class IslandResidentReviews {
    private static final String APPLICATION_ID = """
            coalesce(m.island_resident_application ->> 'applicationId',
                     m.island_resident_application ->> 'application_id', m.island_resident_application ->> 'id')
            """;
    private static final String PORT_ID = """
            coalesce(m.island_resident_application ->> 'portId', m.island_resident_application ->> 'port_id')
            """;
    private static final String PENDING = " from public.members m where m.island_resident_application ->> 'status' = 'PENDING'";
    private static final String SELECT = """
            select m.id, m.name, %s as application_id, %s as port_id, p.name as port_name,
                   coalesce(m.island_resident_application ->> 'submittedAt',
                            m.island_resident_application ->> 'submitted_at') as submitted_at,
                   cast(m.island_resident_application -> 'evidence' as text) as evidence
            from public.members m left join public.ports p on cast(p.id as text) = %s
            where m.island_resident_application ->> 'status' = 'PENDING'
            """.formatted(APPLICATION_ID, PORT_ID, PORT_ID);

    private final JdbcTemplate jdbc;
    private final RowMapper<Application> applications;

    public IslandResidentReviews(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.applications = (row, index) -> {
            String evidence = row.getString("evidence");
            return new Application(row.getLong("id"), row.getString("name"), row.getString("application_id"),
                    row.getString("port_id"), row.getString("port_name"), row.getString("submitted_at"),
                    evidence == null ? null : json.readTree(evidence));
        };
    }

    /** 같은 읽기 스냅샷에서 대기 목록과 건수를 계산합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<Application> list(int page, int size) {
        long total = Objects.requireNonNull(jdbc.queryForObject("select count(*)" + PENDING, Long.class));
        var content = jdbc.query(SELECT + " order by m.id limit ? offset ?", applications, size, (long) page * size);
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    /** 회원과 신청 ID가 모두 일치하는 현재 대기 신청을 조회합니다. */
    @Transactional(readOnly = true)
    public Application detail(long memberId, String applicationId) {
        return jdbc.query(SELECT + " and m.id = ? and " + APPLICATION_ID + " = ?",
                applications, memberId, applicationId).stream().findFirst().orElseThrow(() ->
                new AdminRequestException(HttpStatus.NOT_FOUND, "ISLAND_APPLICATION_NOT_FOUND",
                        "현재 심사 대기 중인 신청을 찾을 수 없습니다."));
    }

    /** 승인과 반려에 필요한 입력을 검증하고 현재 신청의 전이는 DB 함수에 맡깁니다. */
    @Transactional
    public void decide(long memberId, String applicationId, long reviewerId, Decision decision,
                       LocalDate validUntil, String rejectionReason) {
        String reason = rejectionReason == null ? null : rejectionReason.strip();
        if (decision == Decision.APPROVED && (validUntil == null || reason != null)) {
            throw invalid("승인에는 유효 종료일을 입력해 주세요.");
        }
        if (decision == Decision.REJECTED && (validUntil != null || reason == null || reason.isEmpty())) {
            throw invalid("반려에는 고객에게 표시할 사유를 입력해 주세요.");
        }
        // 공유 DB가 신청 ID에 UUID, 결정에 enum을 써도 PostgreSQL이 인수 타입을 결정하도록 전달합니다.
        var applied = jdbc.query("select public.decide_island_resident_application(?, ?, ?, ?, ?, ?)",
                statement -> {
                    statement.setLong(1, memberId);
                    statement.setObject(2, applicationId, java.sql.Types.OTHER);
                    statement.setLong(3, reviewerId);
                    statement.setObject(4, decision.name(), java.sql.Types.OTHER);
                    statement.setObject(5, validUntil, java.sql.Types.DATE);
                    statement.setObject(6, reason, java.sql.Types.OTHER);
                }, result -> result.next() && result.getBoolean(1));
        // 이미 처리됐거나 새 신청으로 교체되었으면 화면에서 목록을 다시 읽습니다.
        if (!Boolean.TRUE.equals(applied)) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "ISLAND_APPLICATION_CHANGED",
                    "이미 처리됐거나 신청이 변경되었습니다. 목록을 새로고침해 주세요.");
        }
    }

    private static AdminRequestException invalid(String message) {
        return new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_ISLAND_APPLICATION_DECISION", message);
    }

    public enum Decision { APPROVED, REJECTED }

    public record Application(long memberId, String applicantName, String applicationId, String portId,
                              String portName, String submittedAt, JsonNode evidence) {
        public String getStatus() {
            return "PENDING";
        }
    }
}
