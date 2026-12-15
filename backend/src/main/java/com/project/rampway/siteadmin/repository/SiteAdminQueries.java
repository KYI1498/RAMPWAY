package com.project.rampway.siteadmin.repository;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.siteadmin.domain.SiteBoard;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 사이트 관리자 화면의 목록, 상세 및 대시보드 집계에 쓰이는 조회를 관리합니다. */
@Repository
public class SiteAdminQueries {
    public static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private static final String RESERVATION = """
            r.id, r.reservation_number as "reservationNumber", r.booker_type as "bookerType",
            r.member_id as "memberId", r.booker_name as "bookerName", r.voyage_id as "voyageId",
            r.status, r.created_at as "createdAt"
            """;
    private static final String INQUIRY = """
            id, member_id as "memberId", title, created_at as "createdAt",
            case when answered_at is null then 'RECEIVED' else 'ANSWERED' end as status
            """;
    private final JdbcClient jdbc;

    SiteAdminQueries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public AdminPage<Map<String, Object>> reservations(String keyword, String type, String status, LocalDate date,
                                                Long memberId, int page, int size) {
        var where = new LinkedHashMap<String, Object>();
        where.put("keyword", pattern(keyword));
        where.put("type", type);
        where.put("status", status);
        where.put("memberId", memberId);
        where.put("start", date == null ? null : date.atStartOfDay(KOREA).toOffsetDateTime());
        where.put("end", date == null ? null : date.plusDays(1).atStartOfDay(KOREA).toOffsetDateTime());
        return page(RESERVATION, """
                from reservations r where (r.reservation_number ilike :keyword escape '!' or r.booker_name ilike :keyword escape '!')
                and (cast(:type as text) is null or r.booker_type = :type)
                and (cast(:status as text) is null or r.status = :status)
                and (cast(:memberId as bigint) is null or r.member_id = :memberId)
                and (cast(:start as timestamptz) is null or r.created_at >= :start)
                and (cast(:end as timestamptz) is null or r.created_at < :end)
                """, "r.created_at desc, r.id desc", where, page, size);
    }

    public Map<String, Object> reservation(long id) {
        var result = row("select " + RESERVATION + """
                , boarding_stop_id as "boardingStopId", alighting_stop_id as "alightingStopId"
                from reservations r where r.id = :id
                """, Map.of("id", id));
        result.put("passengers", children("select id, name, status from passengers where reservation_id = :id order by id", id));
        result.put("vehicles", children("""
                select id, plate_number as "plateNumber", status from reservation_vehicles where reservation_id = :id order by id
                """, id));
        result.put("payments", children("""
                select id as "paymentId", order_number as "paymentOrderNumber", amount, status, paid_at as "paidAt"
                from payments where reservation_id = :id order by id
                """, id));
        result.put("refunds", children("""
                select f.id as "refundId", f.payment_id as "paymentId", f.refund_amount as "refundAmount",
                       f.status, f.refunded_at as "refundedAt"
                from refunds f join payments p on p.id = f.payment_id where p.reservation_id = :id order by f.id
                """, id));
        return result;
    }

    public AdminPage<Map<String, Object>> inquiries(String status, Long memberId, String keyword, int page, int size) {
        var params = new LinkedHashMap<String, Object>();
        params.put("status", status);
        params.put("memberId", memberId);
        params.put("keyword", pattern(keyword));
        return page(INQUIRY, """
                from site_inquiries_records where title ilike :keyword escape '!'
                and (cast(:memberId as bigint) is null or member_id = :memberId)
                and (cast(:status as text) is null or (answered_at is null and :status in ('RECEIVED', 'UNANSWERED'))
                    or (answered_at is not null and :status = 'ANSWERED'))
                """, "created_at desc, id desc", params, page, size);
    }

    public Map<String, Object> inquiry(long id) {
        var result = row("select " + INQUIRY + ", body, answer_body, answered_at, answered_by from site_inquiries_records where id = :id",
                Map.of("id", id));
        Object body = result.remove("answer_body");
        Object answeredAt = result.remove("answered_at");
        Object answeredBy = result.remove("answered_by");
        result.put("answer", body == null ? null : Map.of("body", body, "answeredAt", answeredAt, "answeredBy", answeredBy));
        return result;
    }

    public AdminPage<Map<String, Object>> posts(SiteBoard board, String status, String keyword, int page, int size) {
        var params = new LinkedHashMap<String, Object>();
        params.put("status", status);
        params.put("keyword", pattern(keyword));
        return page(board.fields(), """
                from %s where deleted_at is null and (cast(:status as text) is null or %s = :status)
                and %s ilike :keyword escape '!'
                """.formatted(board.table, board.status, board.title), "created_at desc, id desc", params, page, size);
    }

    public AdminPage<Map<String, Object>> refunds(String status, int page, int size) {
        return page("""
                id as "refundId", payment_id as "paymentId", refund_amount as "refundAmount",
                status, refunded_at as "refundedAt", requested_at as "requestedAt"
                """, "from refunds where status = :status", "requested_at desc, id desc", Map.of("status", status), page, size);
    }

    public AdminPage<Map<String, Object>> cancellations(String status, int page, int size) {
        return page("""
                id, reservation_id as "reservationId", status, reason, requested_at as "requestedAt"
                """, """
                from site_cancellation_requests_records where status = :status
                and exists (select 1 from reservations r where r.id = reservation_id
                    and r.status in ('PENDING', 'CONFIRMED', 'PARTIALLY_CANCELLED'))
                """, "requested_at desc, id desc",
                Map.of("status", status), page, size);
    }

    public Map<String, Object> post(SiteBoard board, long id, boolean publishedOnly) {
        var result = row("select " + board.fields() + ", " + board.content + " as " + board.content + " from " + board.table
                + " where id = :id and deleted_at is null" + (publishedOnly ? " and " + board.status + " = 'PUBLISHED'" : ""),
                Map.of("id", id));
        result.put("attachments", children("""
                select id, original_name as "fileName", mime_type as "contentType", file_size as "sizeBytes"
                from attachments where %s = :id and deleted_at is null and file_data is not null order by display_order, id
                """.formatted(board.attachmentParent), id));
        return result;
    }

    public Map<String, Object> row(String sql, Map<String, ?> params) {
        return jdbc.sql(sql).params(params).query().listOfRows().stream().findFirst().map(LinkedHashMap::new)
                .orElseThrow(() -> new AdminRequestException(HttpStatus.NOT_FOUND, "NOT_FOUND", "대상을 찾을 수 없습니다."));
    }

    private List<Map<String, Object>> children(String sql, long id) {
        return jdbc.sql(sql).param("id", id).query().listOfRows();
    }

    private AdminPage<Map<String, Object>> page(String fields, String from, String order, Map<String, ?> params, int page, int size) {
        long total = jdbc.sql("select count(*) " + from).params(params).query(Long.class).single();
        var items = jdbc.sql("select " + fields + " " + from + " order by " + order + " limit :limit offset :offset")
                .params(params).param("limit", size).param("offset", (long) page * size).query().listOfRows();
        return new AdminPage<>(items, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    private String pattern(String keyword) {
        return "%" + keyword.strip().replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
    }
}
