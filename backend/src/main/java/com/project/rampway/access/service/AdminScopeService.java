package com.project.rampway.access.service;

import com.project.rampway.member.domain.MemberRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.List;

/** 화면 초기화용 담당 범위를 반환합니다. 운영 API는 요청 시 활성 배정을 다시 검사합니다. */
@Service
public class AdminScopeService {
    private final JdbcClient jdbc;

    public AdminScopeService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Scope read(long member, MemberRole role) {
        if (role == MemberRole.VESSEL_MANAGER) {
            var vessels = jdbc.sql("""
                    select vessel_id from vessel_assignments
                    where member_id = :member and ended_at is null order by vessel_id
                    """).param("member", member).query(Long.class).list();
            return new Scope(vessels, List.of(), List.of());
        }
        if (role == MemberRole.FIELD_MANAGER) {
            var stops = jdbc.sql("""
                    select s.id, s.port_id from stop_assignments a join voyage_stops s on s.id = a.voyage_stop_id
                    where a.member_id = :member and a.ended_at is null order by s.id
                    """).param("member", member)
                    .query((row, index) -> new StopScope(row.getLong(1), row.getLong(2))).list();
            return new Scope(List.of(), stops.stream().map(StopScope::id).toList(),
                    stops.stream().map(StopScope::portId).distinct().sorted().toList());
        }
        return new Scope(List.of(), List.of(), List.of());
    }

    public record Scope(List<Long> vesselIds, List<Long> voyageStopIds, List<Long> portIds) {}
    private record StopScope(long id, long portId) {}
}
