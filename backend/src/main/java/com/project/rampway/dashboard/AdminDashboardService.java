package com.project.rampway.dashboard;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.util.List;

/** 관리자 역할과 활성 담당 배정에 맞는 대시보드 집계를 조회합니다. */
@Service
public class AdminDashboardService {
    private final RampwayMemberRepository members;
    private final JdbcClient jdbc;

    public AdminDashboardService(RampwayMemberRepository members, JdbcClient jdbc) {
        this.members = members;
        this.jdbc = jdbc;
    }

    @Transactional
    public DashboardSummary summary(long actor) {
        var role = members.findByIdForUpdate(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(member -> member.getRole()).orElseThrow(AdminDashboardService::forbidden);
        if (role == MemberRole.SUPER_ADMIN) {
            var counts = jdbc.sql("""
                    select (select count(*) from members where status = 'ACTIVE'),
                        (select count(*) from vessel_assignments where ended_at is null),
                        (select count(*) from stop_assignments where ended_at is null),
                        (select count(*) from voyages where status in ('BOARDING','SAILING','DELAYED'))
                    """).query((row, index) -> new SystemCounts(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4))).single();
            return new DashboardSummary(role, counts, List.of());
        }
        if (role != MemberRole.FIELD_MANAGER && role != MemberRole.VESSEL_MANAGER) {
            throw forbidden();
        }
        String assignment = role == MemberRole.FIELD_MANAGER
                ? "join stop_assignments a on a.voyage_stop_id = s.id"
                : "join vessel_assignments a on a.vessel_id = v.vessel_id";
        var stops = jdbc.sql("""
                select v.id, s.id, d.name, v.voyage_number, s.status,
                    count(rv.id) filter (where rv.status = 'RESERVED'),
                    count(rv.id) filter (where rv.status = 'CHECKED_IN'),
                    count(rv.id) filter (where rv.status = 'LOADED'),
                    count(rv.id) filter (where rv.status = 'UNLOADED')
                from voyage_stops s join voyages v on v.id = s.voyage_id join ports d on d.id = s.port_id
                """ + assignment + """

                left join reservations r on r.voyage_id = v.id and (r.boarding_stop_id = s.id or r.alighting_stop_id = s.id)
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                left join reservation_vehicles rv on rv.reservation_id = r.id
                where a.member_id = :actor and a.ended_at is null and v.status not in ('COMPLETED','CANCELLED')
                group by v.id,s.id,d.id order by v.operation_date, v.id, s.stop_order limit 50
                """).param("actor", actor).query((row, index) -> new StopCounts(row.getLong(1), row.getLong(2),
                row.getString(3), row.getString(4), row.getString(5), row.getLong(6), row.getLong(7),
                row.getLong(8), row.getLong(9))).list();
        return new DashboardSummary(role, null, stops);
    }

    private static AdminRequestException forbidden() {
        return new AdminRequestException(HttpStatus.FORBIDDEN, "DASHBOARD_FORBIDDEN", "Manager access required.");
    }

    public record DashboardSummary(MemberRole role, SystemCounts system, List<StopCounts> stops) {}
    public record SystemCounts(long activeMembers, long vesselAssignments, long stopAssignments, long activeVoyages) {}
    public record StopCounts(long voyageId, long voyageStopId, String portName, String voyageNumber, String stopStatus,
                             long reserved, long checkedIn, long loaded, long unloaded) {}
}
