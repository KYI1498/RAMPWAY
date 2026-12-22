package com.project.rampway.dashboard.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

// 보고서마다 기간과 담당 권한을 확인하고 DB에서 집계·페이징한다.
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class AdminReportService {
    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper json;

    public AdminReportService(NamedParameterJdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public enum Kind { SALES, ADMIN_ACTIVITY, ISLAND_OPERATIONS, PLACEMENT_HISTORY }

    public AdminPage<JsonNode> report(long actor, Kind kind, LocalDate from, LocalDate to,
                                      Long portId, Long vesselId, int page, int size) {
        if (jdbc.queryForObject("select count(*) from members where id=:id and role='SUPER_ADMIN' and status='ACTIVE' and deleted_at is null",
                Map.of("id",actor), Long.class) == 0)
            throw new AdminRequestException(HttpStatus.FORBIDDEN,"FORBIDDEN","최고관리자 권한이 필요합니다.");
        if (from == null || to == null || to.isBefore(from) || to.toEpochDay()-from.toEpochDay() > 365
                || page < 0 || size < 1 || size > 100 || (portId != null && portId < 1)
                || (vesselId != null && vesselId < 1) || (kind == Kind.ADMIN_ACTIVITY && (portId != null || vesselId != null)))
            throw new AdminRequestException(HttpStatus.BAD_REQUEST,"INVALID_REPORT_FILTER","조회 기간과 필터를 확인해 주세요.");
        var params = new MapSqlParameterSource()
                .addValue("start", Timestamp.from(from.atStartOfDay(SEOUL).toInstant()))
                .addValue("end", Timestamp.from(to.plusDays(1).atStartOfDay(SEOUL).toInstant()))
                .addValue("port",portId,java.sql.Types.BIGINT).addValue("vessel",vesselId,java.sql.Types.BIGINT)
                .addValue("limit",size).addValue("offset",(long)page*size);
        String sql = switch(kind) {
            case SALES -> SALES;
            case ADMIN_ACTIVITY -> ACTIVITY;
            case ISLAND_OPERATIONS -> ISLAND;
            case PLACEMENT_HISTORY -> PLACEMENT;
        };
        long total = jdbc.queryForObject("select count(*) from ("+sql+") report",params,Long.class);
        String order = switch(kind) {
            case SALES -> "\"date\" desc";
            case ADMIN_ACTIVITY -> "\"adminId\"";
            case ISLAND_OPERATIONS -> "coalesce(\"actualArrivalAt\",\"scheduledArrivalAt\") desc,\"voyageStopId\" desc";
            case PLACEMENT_HISTORY -> "coalesce(\"approvedAt\",\"createdAt\") desc,\"planId\" desc";
        };
        var rows = jdbc.query("select row_to_json(report)::text from ("+sql+") report order by "+order+" limit :limit offset :offset",
                params,(rs,n)->json.readTree(rs.getString(1)));
        return new AdminPage<>(rows,page,size,total,(int)((total+size-1)/size));
    }

    // 결제는 paid_at, 완료 환불은 refunded_at 기준으로 각각 해당 날짜에 합산한다.
    private static final String SALES = """
        select report_date as "date", sum(sales)::bigint as "salesAmount",
               sum(refunds)::bigint as "refundAmount", (sum(sales)-sum(refunds))::bigint as "netAmount"
        from (
          select (p.paid_at at time zone 'Asia/Seoul')::date as report_date,p.amount sales,0::bigint refunds
          from payments p join reservations r on r.id=p.reservation_id
          join voyages v on v.id=r.voyage_id join voyage_stops s on s.id=r.boarding_stop_id
          where p.paid_at>=:start and p.paid_at<:end
            and (cast(:port as bigint) is null or s.port_id=:port)
            and (cast(:vessel as bigint) is null or v.vessel_id=:vessel)
          union all
          select (f.refunded_at at time zone 'Asia/Seoul')::date,0::bigint,f.refund_amount
          from refunds f join payments p on p.id=f.payment_id join reservations r on r.id=p.reservation_id
          join voyages v on v.id=r.voyage_id join voyage_stops s on s.id=r.boarding_stop_id
          where f.status='COMPLETED' and f.refunded_at>=:start and f.refunded_at<:end
            and (cast(:port as bigint) is null or s.port_id=:port)
            and (cast(:vessel as bigint) is null or v.vessel_id=:vessel)
        ) e group by report_date order by report_date desc
        """;

    // 저장된 처리자와 시각이 있는 업무만 집계한다. 수정 답변도 별도 건으로 센다.
    private static final String ACTIVITY = """
        select e.actor_id as "adminId",m.login_id as "loginId",
          count(*) filter(where kind='ANSWER') as "answers",
          count(*) filter(where kind='EDIT') as "answerEdits",
          count(*) filter(where kind='REVIEW') as "residentReviews",
          count(*) filter(where kind='REFUND') as "completedRefunds",
          count(*) filter(where kind='PLACEMENT') as "placementApprovals"
        from (
          select (i->>'answeredBy')::bigint actor_id,(i->'answer'->>'createdAt')::timestamptz at_time,'ANSWER' kind
          from members u cross join lateral jsonb_array_elements(u.inquiries) i
          where i->>'answeredBy' is not null
          union all
          select (h->>'actorId')::bigint,(h->>'editedAt')::timestamptz,'EDIT'
          from members u cross join lateral jsonb_array_elements(u.inquiries) i
          cross join lateral jsonb_array_elements(coalesce(i->'answerHistory','[]'::jsonb)) h
          union all
          select (island_resident_application->>'reviewedBy')::bigint,
            (island_resident_application->>'reviewedAt')::timestamptz,'REVIEW'
          from members where island_resident_application->>'reviewedBy' is not null
          union all
          select (refund_details->>'completedBy')::bigint,refunded_at,'REFUND'
          from refunds where status='COMPLETED' and refund_details->>'completedBy' is not null
          union all
          select approved_by,approved_at,'PLACEMENT' from placement_plans
          where approved_by is not null
        ) e join members m on m.id=e.actor_id
        where e.at_time>=:start and e.at_time<:end
        group by e.actor_id,m.login_id order by e.actor_id
        """;

    // 기항지별 운항 이력은 실제 입항 시각을 우선하고 없으면 예정 입항 시각을 사용한다.
    private static final String ISLAND = """
        select s.id as "voyageStopId",v.id as "voyageId",v.vessel_id as "vesselId",
          s.port_id as "portId",p.name as "portName",s.stop_order as "stopOrder",
          s.scheduled_arrival_at as "scheduledArrivalAt",s.actual_arrival_at as "actualArrivalAt",
          s.actual_departure_at as "actualDepartureAt",s.status as "status"
        from voyage_stops s join voyages v on v.id=s.voyage_id join ports p on p.id=s.port_id
        where coalesce(s.actual_arrival_at,s.scheduled_arrival_at)>=:start
          and coalesce(s.actual_arrival_at,s.scheduled_arrival_at)<:end
          and (cast(:port as bigint) is null or s.port_id=:port)
          and (cast(:vessel as bigint) is null or v.vessel_id=:vessel)
        order by coalesce(s.actual_arrival_at,s.scheduled_arrival_at) desc,s.id desc
        """;

    // 승인 시각이 없으면 배치안 생성 시각을 사용하여 초안도 조회한다.
    private static final String PLACEMENT = """
        select p.id as "planId",p.voyage_stop_id as "voyageStopId",p.voyage_id as "voyageId",
          p.vessel_id as "vesselId",s.port_id as "portId",p.version as "version",
          p.status as "status",p.plan_type as "planType",p.approved_by as "approvedBy",
          p.approved_at as "approvedAt",p.created_at as "createdAt"
        from placement_plans p join voyage_stops s on s.id=p.voyage_stop_id
        where coalesce(p.approved_at,p.created_at)>=:start and coalesce(p.approved_at,p.created_at)<:end
          and (cast(:port as bigint) is null or s.port_id=:port)
          and (cast(:vessel as bigint) is null or p.vessel_id=:vessel)
        order by coalesce(p.approved_at,p.created_at) desc,p.id desc
        """;
}
