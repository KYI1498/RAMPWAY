package com.project.rampway.siteadmin.service;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.siteadmin.repository.SiteAdminQueries;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** 왕복 주문번호를 두 예약에 연결하고 기존 결제·환불을 함께 조회합니다. */
@Service
public class RoundTripOrders {
    private final JdbcClient jdbc;
    private final SiteAdminQueries queries;

    public RoundTripOrders(JdbcClient jdbc, SiteAdminQueries queries) {
        this.jdbc = jdbc;
        this.queries = queries;
    }

    /** 두 구간과 연결 결제·환불을 같은 읽기 스냅샷에서 조회합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Order get(String orderNumber) {
        long rootId = orderRoot(orderNumber).orElseThrow(() ->
                new AdminRequestException(HttpStatus.NOT_FOUND, "ROUND_TRIP_NOT_FOUND", "Round trip not found."));
        return read(orderNumber, rootId);
    }

    /** 동일한 연결의 재요청은 기존 결과를 반환하며 새 결제나 환불은 생성하지 않습니다. */
    @Transactional
    public Order link(String orderNumber, long outboundId, long returnId) {
        if (outboundId == returnId) throw invalid("Use two different reservations.");

        jdbc.sql("select pg_advisory_xact_lock(hashtextextended('round-trip:' || :number, 0))")
                .param("number", orderNumber).query((row, index) -> true).single();
        var existing = orderRoot(orderNumber);
        if (existing.isPresent()) {
            if (!legs(existing.get()).equals(List.of(new Leg("OUTBOUND", outboundId), new Leg("RETURN", returnId)))) {
                throw conflict();
            }
            return read(orderNumber, existing.get());
        }

        // 서로 다른 왕복 조합을 동시에 요청해도 예약 잠금은 항상 ID 오름차순으로 획득합니다.
        var bookings = jdbc.sql("""
                select r.booker_type, b.port_id as departure_port, a.port_id as arrival_port,
                       b.scheduled_departure_at,
                       case when r.booker_type = 'MEMBER' then cast(r.member_id as text)
                            else r.booker_email end as owner_key
                from reservations r
                join voyage_stops b on b.id = r.boarding_stop_id
                join voyage_stops a on a.id = r.alighting_stop_id
                where r.id in (:outbound, :returnId)
                order by r.id for update of r
                """).param("outbound", outboundId).param("returnId", returnId)
                .query((row, index) -> new Booking(row.getString("booker_type"),
                        row.getLong("departure_port"), row.getLong("arrival_port"),
                        row.getObject("scheduled_departure_at", OffsetDateTime.class), row.getString("owner_key"))).list();
        if (bookings.size() != 2) throw invalid("Both reservations must have boarding and alighting stops.");
        var outbound = bookings.get(outboundId < returnId ? 0 : 1);
        var returning = bookings.get(outboundId < returnId ? 1 : 0);
        if (!outbound.bookerType.equals(returning.bookerType) || outbound.ownerKey == null
                || !outbound.ownerKey.equals(returning.ownerKey)) {
            throw invalid("Both reservations must belong to the same booker.");
        }
        if (outbound.departurePort != returning.arrivalPort || outbound.arrivalPort != returning.departurePort
                || outbound.departureAt == null || returning.departureAt == null
                || !returning.departureAt.isAfter(outbound.departureAt)) {
            throw invalid("The return must travel in the reverse direction and depart after the outbound.");
        }
        // 기존 round_trip_root_id를 활용하되 다른 왕복에 속한 예약은 다시 연결하지 않습니다.
        boolean occupied = jdbc.sql("""
                select exists (
                    select 1 from reservations
                    where (id in (:outbound, :returnId) and round_trip_order_number is not null)
                       or (id = :outbound and round_trip_root_id is not null)
                       or (id = :returnId and round_trip_root_id is not null and round_trip_root_id <> :outbound)
                       or (round_trip_root_id in (:outbound, :returnId) and id <> :returnId)
                )
                """).param("outbound", outboundId).param("returnId", returnId).query(Boolean.class).single();
        if (occupied) throw conflict();
        try {
            jdbc.sql("update reservations set round_trip_root_id = :outbound where id = :returnId")
                    .param("outbound", outboundId).param("returnId", returnId).update();
            jdbc.sql("update reservations set round_trip_order_number = :number where id = :outbound")
                    .param("number", orderNumber).param("outbound", outboundId).update();
        } catch (DuplicateKeyException failure) {
            throw conflict();
        }
        return read(orderNumber, outboundId);
    }

    private java.util.Optional<Long> orderRoot(String number) {
        return jdbc.sql("select id from reservations where round_trip_order_number = :number")
                .param("number", number).query(Long.class).optional();
    }

    private List<Leg> legs(long rootId) {
        return jdbc.sql("""
                select 'OUTBOUND' as direction, id as reservation_id from reservations where id = :root
                union all
                select 'RETURN', id from reservations where round_trip_root_id = :root
                order by direction
                """).param("root", rootId).query((row, index) -> new Leg(row.getString(1), row.getLong(2))).list();
    }

    /** 단일 예약 상세 조회를 재사용해 환불 ID와 결제 필드를 동일하게 제공합니다. */
    private Order read(String number, long orderId) {
        var legs = legs(orderId).stream()
                .map(leg -> new LegDetails(leg.direction, leg.reservationId, queries.reservation(leg.reservationId)))
                .toList();
        return new Order(number, legs);
    }

    private static AdminRequestException invalid(String detail) {
        return new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_ROUND_TRIP", detail);
    }

    private static AdminRequestException conflict() {
        return new AdminRequestException(HttpStatus.CONFLICT, "ROUND_TRIP_LINK_CONFLICT",
                "This order number or one of its reservations already has a different round-trip link.");
    }

    private record Leg(String direction, long reservationId) {}
    private record Booking(String bookerType, long departurePort, long arrivalPort,
                           OffsetDateTime departureAt, String ownerKey) {}

    public record LegDetails(String direction, long reservationId, Map<String, Object> reservation) {}
    public record Order(String orderNumber, List<LegDetails> legs) {}
}
