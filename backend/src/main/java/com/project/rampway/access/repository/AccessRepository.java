package com.project.rampway.access.repository;

import com.project.rampway.access.domain.AssignmentType;
import com.project.rampway.access.dto.AccessAuditResponse;
import com.project.rampway.access.dto.AssignmentResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 담당 배정을 조회·저장하고 감사 이력을 기록합니다. */
@Repository
public class AccessRepository {
    private static final RowMapper<AssignmentResponse> ASSIGNMENT = (row, number) -> new AssignmentResponse(
            row.getLong("id"), row.getLong("member_id"), row.getObject("vessel_id", Long.class),
            row.getObject("voyage_stop_id", Long.class), row.getObject("voyage_id", Long.class),
            row.getString("voyage_number"), row.getString("port_name"), row.getObject("stop_order", Integer.class),
            row.getLong("assigned_by"), row.getObject("assigned_at", OffsetDateTime.class),
            row.getObject("ended_at", OffsetDateTime.class));

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public AccessRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public Page<AssignmentResponse> assignments(AssignmentType type, Long memberId, Long targetId,
                                                Long voyageId, Boolean active, Pageable page) {
        StringBuilder where = new StringBuilder(" where true");
        Map<String, Object> parameters = new LinkedHashMap<>();
        filter(where, parameters, "a.member_id", "member", memberId);
        filter(where, parameters, "a." + type.targetColumn, "target", targetId);
        filter(where, parameters, "s.voyage_id", "voyage", voyageId);
        if (active != null) {
            where.append(active ? " and a.ended_at is null" : " and a.ended_at is not null");
        }
        return page(projection(type), source(type) + where, "a.assigned_at desc, a.id desc",
                parameters, page, ASSIGNMENT);
    }

    public Optional<AssignmentResponse> assignment(AssignmentType type, long id) {
        return jdbc.sql("select " + projection(type) + source(type) + " where a.id = :id")
                .param("id", id).query(ASSIGNMENT).optional();
    }

    public boolean targetExists(AssignmentType type, long target) {
        return jdbc.sql("select exists(select 1 from " + type.targetTable + " where id = :id)")
                .param("id", target).query(Boolean.class).single();
    }

    public Optional<Long> assign(AssignmentType type, long member, long target, long actor) {
        return jdbc.sql("""
                insert into %s (member_id, %s, assigned_by) values (:member, :target, :actor)
                on conflict (member_id, %s) where ended_at is null do nothing returning id
                """.formatted(type.table, type.targetColumn, type.targetColumn))
                .param("member", member).param("target", target).param("actor", actor).query(Long.class).optional();
    }

    public void end(AssignmentType type, long id) {
        jdbc.sql("update " + type.table + " set ended_at = greatest(clock_timestamp(), assigned_at)"
                        + " where id = :id and ended_at is null").param("id", id).update();
    }

    public List<Long> endForMember(AssignmentType type, long member) {
        return jdbc.sql("update " + type.table + " set ended_at = greatest(clock_timestamp(), assigned_at)"
                        + " where member_id = :member and ended_at is null returning id")
                .param("member", member).query(Long.class).list();
    }

    public void audit(long actor, long member, String action, Object before, Object after) {
        jdbc.sql("""
                insert into access_audits (actor_id, target_member_id, action, before_value, after_value)
                values (:actor, :member, :action, cast(:before as jsonb), cast(:after as jsonb))
                """).param("actor", actor).param("member", member).param("action", action)
                .param("before", json.writeValueAsString(before)).param("after", json.writeValueAsString(after)).update();
    }

    public Page<AccessAuditResponse> audits(Long memberId, String action, Pageable page) {
        StringBuilder where = new StringBuilder(" from access_audits where true");
        Map<String, Object> parameters = new LinkedHashMap<>();
        filter(where, parameters, "target_member_id", "member", memberId);
        filter(where, parameters, "action", "action", action);
        return page("*", where.toString(), "created_at desc, id desc", parameters, page,
                (row, number) -> new AccessAuditResponse(row.getLong("id"), row.getLong("actor_id"),
                        row.getLong("target_member_id"), row.getString("action"),
                        json.readTree(row.getString("before_value")), json.readTree(row.getString("after_value")),
                        row.getObject("created_at", OffsetDateTime.class)));
    }

    private static void filter(StringBuilder where, Map<String, Object> parameters,
                               String column, String name, Object value) {
        if (value != null) {
            where.append(" and ").append(column).append(" = :").append(name);
            parameters.put(name, value);
        }
    }

    private <T> Page<T> page(String projection, String source, String order, Map<String, Object> parameters,
                             Pageable page, RowMapper<T> mapper) {
        long total = jdbc.sql("select count(*)" + source).params(parameters).query(Long.class).single();
        var content = jdbc.sql("select " + projection + source + " order by " + order + " limit :size offset :offset")
                .params(parameters).param("size", page.getPageSize()).param("offset", page.getOffset())
                .query(mapper).list();
        return new PageImpl<>(content, page, total);
    }

    private static String source(AssignmentType type) {
        return switch (type) {
            case VESSEL -> " from vessel_assignments a";
            case STOP -> " from stop_assignments a join voyage_stops s on s.id = a.voyage_stop_id"
                    + " join voyages v on v.id = s.voyage_id join ports p on p.id = s.port_id";
        };
    }

    private static String projection(AssignmentType type) {
        return switch (type) {
            case VESSEL -> "a.*, null::bigint as voyage_stop_id, null::bigint as voyage_id,"
                    + " null::text as voyage_number, null::text as port_name, null::integer as stop_order";
            case STOP -> "a.*, null::bigint as vessel_id, s.voyage_id, v.voyage_number, p.name as port_name, s.stop_order";
        };
    }
}
