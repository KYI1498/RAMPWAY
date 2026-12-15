package com.project.rampway.access.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.dashboard.dto.DashboardStatistics;
import com.project.rampway.dashboard.service.AdminDashboardService;
import com.project.rampway.dashboard.service.AdminDashboardService.StopCounts;
import com.project.rampway.dashboard.service.AdminDashboardService.SystemCounts;
import com.project.rampway.member.domain.MemberRole;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 전체 운영 대시보드와 동일한 조건의 목록 및 통합 감사 이력을 조회합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class SuperAdminOverview {
    private static final String UNASSIGNED_VESSELS = """
            from vessels v where v.status = 'ACTIVE'
                and not exists (select 1 from vessel_assignments a where a.vessel_id = v.id and a.ended_at is null)
            """;
    private static final String UNASSIGNED_STOPS = """
            from voyage_stops s join voyages v on v.id = s.voyage_id join ports p on p.id = s.port_id
            where v.status in ('SCHEDULED','BOARDING','SAILING','DELAYED') and s.actual_departure_at is null
                and s.status not in ('DEPARTED','COMPLETED','CANCELLED') and (s.boarding_allowed or s.alighting_allowed)
                and not exists (select 1 from stop_assignments a where a.voyage_stop_id = s.id and a.ended_at is null)
            """;
    // 기존 계정 감사 계약은 유지하고, 통합 화면에서 업무 감사 기록을 함께 정렬합니다.
    private static final String ACTIVITIES = """
            with timeline as (
                select 'MEMBER' as target_type, id, actor_id, target_member_id as target_id, action,
                    before_value, after_value, created_at from access_audits
                union all
                select target_type, id, actor_id, target_id, action, before_value, after_value, created_at
                from admin_operation_audits_records
            )
            """;
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AdminDashboardService dashboards;

    public SuperAdminOverview(JdbcClient jdbc, ObjectMapper json, AdminDashboardService dashboards) {
        this.jdbc = jdbc;
        this.json = json;
        this.dashboards = dashboards;
    }

    /** 기존 통계에 목록과 같은 조건의 운영 카드 집계와 최근 활동을 추가합니다. */
    public Summary summary(long actor) {
        var existing = dashboards.summary(actor);
        var counts = new Counts(count("from voyages"), count("from reservations"), count("from voyages where status = 'DELAYED'"),
                count("from refunds where status in ('REQUESTED','PROCESSING')"), count(UNASSIGNED_VESSELS), count(UNASSIGNED_STOPS));
        return new Summary(existing.role(), existing.system(), existing.stops(), existing.statistics(), counts,
                activities(null, null, null, 0, 10).content());
    }

    public AdminPage<Map<String, Object>> voyages(String status, int page, int size) {
        var params = new LinkedHashMap<String, Object>();
        params.put("status", status);
        return page("""
                id as "voyageId", voyage_number as "voyageNumber", vessel_id as "vesselId",
                operation_date as "operationDate", status, scheduled_departure_at as "scheduledDepartureAt",
                scheduled_arrival_at as "scheduledArrivalAt"
                """, "from voyages where (cast(:status as text) is null or status = :status)",
                "scheduled_departure_at desc, id desc", params, page, size);
    }

    public AdminPage<Map<String, Object>> gaps(Gap target, int page, int size) {
        return switch (target) {
            case VESSEL -> page("v.id as \"vesselId\", v.name as \"vesselName\"", UNASSIGNED_VESSELS, "v.id", Map.of(), page, size);
            case STOP -> page("""
                    s.id as "voyageStopId", s.voyage_id as "voyageId", s.port_id as "portId", p.name as "portName",
                    v.voyage_number as "voyageNumber", s.scheduled_departure_at as "scheduledDepartureAt"
                    """, UNASSIGNED_STOPS, "v.operation_date, v.id, s.stop_order", Map.of(), page, size);
        };
    }

    /** 계정과 운영 감사 데이터를 통합해 대상 유형, 식별자 및 시간으로 정렬합니다. */
    public AdminPage<Activity> activities(String type, Long targetId, String action, int page, int size) {
        String filter = """
                from timeline where (cast(:type as text) is null or target_type = :type)
                    and (cast(:targetId as bigint) is null or target_id = :targetId)
                    and (cast(:action as text) is null or action = :action)
                """;
        var params = new LinkedHashMap<String, Object>();
        params.put("type", type);
        params.put("targetId", targetId);
        params.put("action", action);
        long total = jdbc.sql(ACTIVITIES + "select count(*) " + filter).params(params).query(Long.class).single();
        var content = jdbc.sql(ACTIVITIES + "select * " + filter
                        + " order by created_at desc, target_type, id desc limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new Activity(row.getString("target_type") + ":" + row.getLong("id"),
                        row.getString("target_type"), row.getLong("target_id"), row.getLong("actor_id"), row.getString("action"),
                        json.readTree(row.getString("before_value")), json.readTree(row.getString("after_value")),
                        row.getObject("created_at", OffsetDateTime.class))).list();
        return result(content, page, size, total);
    }

    private long count(String from) {
        return jdbc.sql("select count(*) " + from).query(Long.class).single();
    }

    private AdminPage<Map<String, Object>> page(String fields, String from, String order, Map<String, ?> params, int page, int size) {
        long total = jdbc.sql("select count(*) " + from).params(params).query(Long.class).single();
        var content = jdbc.sql("select " + fields + " " + from + " order by " + order + " limit :size offset :offset")
                .params(params).param("size", size).param("offset", (long) page * size).query().listOfRows();
        return result(content, page, size, total);
    }

    private <T> AdminPage<T> result(List<T> content, int page, int size, long total) {
        return new AdminPage<>(content, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    public enum Gap { VESSEL, STOP }
    public enum ActivityTarget { MEMBER, REFUND, VOYAGE }
    public record Activity(String id, String targetType, long targetId, long actorId, String action,
                           JsonNode before, JsonNode after, OffsetDateTime createdAt) {}
    public record Counts(long totalVoyages, long totalReservations, long delayedVoyages, long pendingRefunds,
                         long unassignedVessels, long unassignedStops) {}
    public record Summary(MemberRole role, SystemCounts system, List<StopCounts> stops, DashboardStatistics statistics,
                          Counts counts, List<Activity> recentActivity) {}
}
