package com.project.rampway.dashboard.repository;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

// 대시보드 집계는 필요한 항차만 SQL에서 합산해 예약·차량 엔티티를 전부 읽지 않는다.
@Repository
public class DashboardAggregateRepository {
    private final NamedParameterJdbcTemplate db;

    public DashboardAggregateRepository(NamedParameterJdbcTemplate db) { this.db = db; }

    public record VoyageTotals(long online, long onsite, long waiting, long loaded, long unloaded, BigDecimal actualWeightKg) {}

    public Map<Long, VoyageTotals> voyages(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = db.query("""
            with bookings as (
              select id, voyage_id, booking_channel from reservations
              where voyage_id in (:ids) and status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
            ), cars as (
              select b.voyage_id, count(*) filter (where v.status in ('RESERVED','CHECKED_IN')) waiting,
                count(*) filter (where v.status='LOADED') loaded,
                count(*) filter (where v.status='UNLOADED') unloaded,
                coalesce(sum(v.actual_weight_kg) filter (where v.status='LOADED'),0) weight
              from bookings b join reservation_vehicles v on v.reservation_id=b.id group by b.voyage_id
            )
            select b.voyage_id, count(*) filter (where b.booking_channel='ONLINE') online,
              count(*) filter (where b.booking_channel='ONSITE') onsite,
              coalesce(c.waiting,0) waiting, coalesce(c.loaded,0) loaded,
              coalesce(c.unloaded,0) unloaded, coalesce(c.weight,0) weight
            from bookings b left join cars c on c.voyage_id=b.voyage_id
            group by b.voyage_id,c.waiting,c.loaded,c.unloaded,c.weight
            """, Map.of("ids", ids), (rs, n) -> Map.entry(rs.getLong("voyage_id"),
                new VoyageTotals(rs.getLong("online"), rs.getLong("onsite"), rs.getLong("waiting"),
                    rs.getLong("loaded"), rs.getLong("unloaded"), rs.getBigDecimal("weight"))));
        return rows.stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    // 실제 위치가 기록된 선적 차량 면적을 갑판별로 합산한다.
    public Map<Long, Map<Long, Long>> deckAreas(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = db.query("""
            select voyage_id, (actual_position->>'deckId')::bigint deck_id,
              sum(length_mm::bigint * width_mm::bigint) area
            from reservation_vehicles where voyage_id in (:ids) and status='LOADED'
              and jsonb_typeof(actual_position->'deckId')='number'
            group by voyage_id, (actual_position->>'deckId')::bigint
            """, Map.of("ids", ids), (rs, n) -> new long[]{rs.getLong(1), rs.getLong(2), rs.getLong(3)});
        Map<Long, Map<Long, Long>> result = new HashMap<>();
        rows.forEach(r -> result.computeIfAbsent(r[0], k -> new HashMap<>()).put(r[1], r[2]));
        return result;
    }

    public record FieldRow(long voyageId, long stopId, String portName, String voyageNumber, String vesselName, String status,
                           Instant departure, Instant voyageDeparture, Instant actualDeparture, long reserved, long checkedIn,
                           long loaded, long unloaded, long verification, long awaiting, long noShow, long boarded) {}
    public record FieldTotals(long stops, long reserved, long verification, long awaiting, long noShow, long boarded) {}

    // 담당 기항지와 한국 날짜 범위를 먼저 제한한 후 예약별 상태를 DB에서 집계한다.
    private static final String FIELD_SQL = """
        with scoped as (
          select s.id, s.voyage_id, p.name port_name, v.voyage_number, ship.name vessel_name, s.status,
                 s.scheduled_departure_at, v.scheduled_departure_at as voyage_departure_at, s.actual_departure_at
          from voyage_stops s join voyages v on v.id=s.voyage_id join ports p on p.id=s.port_id
          join vessels ship on ship.id=v.vessel_id
          where s.boarding_allowed and v.operation_date = :day
            and s.status <> 'CANCELLED' and v.status <> 'CANCELLED'
            and exists (select 1 from stop_assignments a where a.member_id=:actor
                        and a.voyage_stop_id=s.id and a.ended_at is null)
        ), metrics as (
          select s.*, coalesce(c.reserved,0) reserved, coalesce(c.checked,0) checked,
            coalesce(c.loaded,0) loaded, coalesce(c.unloaded,0) unloaded, coalesce(c.verify,0) verify,
            coalesce(p.awaiting,0) awaiting, coalesce(p.no_show,0) no_show, coalesce(p.boarded,0) boarded
          from scoped s
          left join lateral (
            select count(*) filter(where rv.status='RESERVED') reserved,
              count(*) filter(where rv.status='CHECKED_IN') checked,
              count(*) filter(where rv.status='LOADED') loaded, count(*) filter(where rv.status='UNLOADED') unloaded,
              count(*) filter(where rv.status='CHECKED_IN' and rv.actual_weight_kg is null) verify
            from reservations r join reservation_vehicles rv on rv.reservation_id=r.id
            where r.boarding_stop_id=s.id and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
          ) c on true
          left join lateral (
            select count(*) filter(where p.status='RESERVED' and s.actual_departure_at is null
                     and s.status not in ('DEPARTED','COMPLETED')) awaiting,
              count(*) filter(where p.status='NO_SHOW' or (p.status='RESERVED' and
                     (s.actual_departure_at is not null or s.status in ('DEPARTED','COMPLETED')))) no_show,
              count(*) filter(where p.status in ('BOARDED','ALIGHTED')) boarded
            from reservations r join passengers p on p.reservation_id=r.id
            where r.boarding_stop_id=s.id and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
          ) p on true
        )
        """;

    private Map<String, Object> fieldParams(long actor, LocalDate day) {
        return Map.of("actor", actor, "day", java.sql.Date.valueOf(day));
    }

    public List<FieldRow> fieldRows(long actor, LocalDate day, int page, int size) {
        var params = new HashMap<>(fieldParams(actor, day));
        params.put("limit", size); params.put("offset", (long) page * size);
        // 페이지의 기항지만 먼저 선택해 페이지 밖 예약은 집계하지 않는다.
        String pageSql = FIELD_SQL.replace("), metrics as (",
                "order by s.scheduled_departure_at,s.id limit :limit offset :offset\n), metrics as (");
        return db.query(pageSql + "select * from metrics order by scheduled_departure_at,id",
                params, (rs, n) -> new FieldRow(rs.getLong("voyage_id"), rs.getLong("id"), rs.getString("port_name"),
                    rs.getString("voyage_number"), rs.getString("vessel_name"), rs.getString("status"), rs.getTimestamp("scheduled_departure_at").toInstant(),
                    rs.getTimestamp("voyage_departure_at") == null ? null : rs.getTimestamp("voyage_departure_at").toInstant(),
                    rs.getTimestamp("actual_departure_at") == null ? null : rs.getTimestamp("actual_departure_at").toInstant(),
                    rs.getLong("reserved"), rs.getLong("checked"), rs.getLong("loaded"), rs.getLong("unloaded"),
                    rs.getLong("verify"), rs.getLong("awaiting"), rs.getLong("no_show"), rs.getLong("boarded")));
    }

    // 전체 건수와 상태별 합계는 페이지와 무관하게 반환한다.
    public FieldTotals fieldTotals(long actor, LocalDate day) {
        return db.queryForObject(FIELD_SQL + """
            select count(*) stops, coalesce(sum(reserved),0) reserved, coalesce(sum(verify),0) verify,
              coalesce(sum(awaiting),0) awaiting, coalesce(sum(no_show),0) no_show, coalesce(sum(boarded),0) boarded from metrics
            """, fieldParams(actor, day), (rs, n) -> new FieldTotals(rs.getLong("stops"), rs.getLong("reserved"),
                rs.getLong("verify"), rs.getLong("awaiting"), rs.getLong("no_show"), rs.getLong("boarded")));
    }

    public record VesselCounts(long boarded, long waitingPeople, long loaded, long waitingCars) {}

    // 선박 화면의 현재 항차 페이지에 대해서만 승객·차량 상태를 집계한다.
    public Map<Long, VesselCounts> vesselCounts(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var rows = db.query("""
            with b as (
              select r.id,r.voyage_id,(s.actual_departure_at is null and s.status not in
                ('DEPARTED','COMPLETED','CANCELLED')) is_open
              from reservations r join voyage_stops s on s.id=r.boarding_stop_id
              where r.voyage_id in (:ids) and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
            ), p as (
              select b.voyage_id,count(*) filter(where p.status='BOARDED') boarded,
                count(*) filter(where b.is_open and p.status='RESERVED') waiting
              from b join passengers p on p.reservation_id=b.id group by b.voyage_id
            ), c as (
              select b.voyage_id,count(*) filter(where c.status='LOADED') loaded,
                count(*) filter(where b.is_open and c.status in ('RESERVED','CHECKED_IN')) waiting
              from b join reservation_vehicles c on c.reservation_id=b.id group by b.voyage_id
            )
            select v.id,coalesce(p.boarded,0),coalesce(p.waiting,0),coalesce(c.loaded,0),coalesce(c.waiting,0)
            from voyages v left join p on p.voyage_id=v.id left join c on c.voyage_id=v.id where v.id in (:ids)
            """, Map.of("ids", ids), (rs, n) -> Map.entry(rs.getLong(1), new VesselCounts(
                rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5))));
        return rows.stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public record StopCountsRow(long voyage, long stop, String port, String number, String status,
                                long reserved, long checked, long loaded, long unloaded) {}

    // 배정 범위의 기항지를 먼저 제한하고 차량 상태는 SQL에서 합산한다.
    public List<StopCountsRow> stopCounts(long actor, boolean vesselManager, LocalDate day, int page, int size) {
        var params = new HashMap<String, Object>();
        params.put("actor", actor);
        params.put("vm", vesselManager);
        params.put("day", day == null ? null : java.sql.Date.valueOf(day));
        params.put("size", size);
        params.put("offset", (long) page * size);
        return db.query("""
            with selected as (
              select s.id,s.voyage_id,s.port_id,s.status,v.voyage_number,v.operation_date,s.stop_order
              from voyage_stops s join voyages v on v.id=s.voyage_id
              where s.boarding_allowed
                and (cast(:day as date) is null or v.operation_date = cast(:day as date))
                and s.status <> 'CANCELLED' and v.status <> 'CANCELLED'
                and ((:vm and exists(select 1 from vessel_assignments a where a.member_id=:actor
                  and a.vessel_id=v.vessel_id and a.ended_at is null)) or
                 (not :vm and exists(select 1 from stop_assignments a where a.member_id=:actor
                  and a.voyage_stop_id=s.id and a.ended_at is null)))
              order by v.operation_date,v.id,s.stop_order limit :size offset :offset
            )
            select s.*,p.name port_name,c.* from selected s join ports p on p.id=s.port_id
            left join lateral (
              select count(*) filter(where c.status='RESERVED') reserved,
                count(*) filter(where c.status='CHECKED_IN') checked,
                count(*) filter(where c.status='LOADED') loaded, count(*) filter(where c.status='UNLOADED') unloaded
              from reservations r join reservation_vehicles c on c.reservation_id=r.id
              where r.boarding_stop_id=s.id
                and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
            ) c on true order by s.operation_date,s.voyage_id,s.stop_order
            """, params, (rs, n) -> new StopCountsRow(
                rs.getLong("voyage_id"), rs.getLong("id"), rs.getString("port_name"), rs.getString("voyage_number"),
                rs.getString("status"), rs.getLong("reserved"), rs.getLong("checked"), rs.getLong("loaded"), rs.getLong("unloaded")));
    }

    public long stopCount(long actor, boolean vesselManager, LocalDate day) {
        var params = new HashMap<String, Object>();
        params.put("actor", actor);
        params.put("vm", vesselManager);
        params.put("day", day == null ? null : java.sql.Date.valueOf(day));
        Long count = db.queryForObject("""
            select count(*) from voyage_stops s join voyages v on v.id=s.voyage_id
            where s.boarding_allowed
              and (cast(:day as date) is null or v.operation_date = cast(:day as date))
              and s.status <> 'CANCELLED' and v.status <> 'CANCELLED'
              and ((:vm and exists(select 1 from vessel_assignments a where a.member_id=:actor
                and a.vessel_id=v.vessel_id and a.ended_at is null)) or
               (not :vm and exists(select 1 from stop_assignments a where a.member_id=:actor
                and a.voyage_stop_id=s.id and a.ended_at is null)))
            """, params, Long.class);
        return count == null ? 0 : count;
    }

    // 현장 담당자의 배정 중 조회 날짜와 가장 가까운 운항일을 찾는다.
    public Optional<LocalDate> nearestFieldDate(long actor, LocalDate day) {
        return db.query("""
            select v.operation_date
            from stop_assignments a join voyage_stops s on s.id=a.voyage_stop_id
            join voyages v on v.id=s.voyage_id
            where a.member_id=:actor and a.ended_at is null and s.boarding_allowed
              and s.status <> 'CANCELLED' and v.status <> 'CANCELLED'
              and s.scheduled_departure_at is not null
            order by abs(v.operation_date - cast(:day as date)), v.scheduled_departure_at desc
            limit 1
            """, Map.of("actor", actor, "day", java.sql.Date.valueOf(day)),
            (rs, n) -> rs.getObject("operation_date", LocalDate.class)).stream().findFirst();
    }

    public record Departure(long voyage, long stop, long vessel, String number, String port, Instant departure) {}

    // 담당 선박의 오늘 이후 가장 빠른 미출항 기항지만 조회한다.
    public Optional<Departure> nextDeparture(long actor, LocalDate today) {
        var rows = db.query("""
            select v.id voyage,s.id stop,v.vessel_id,v.voyage_number,p.name,s.scheduled_departure_at
            from voyage_stops s join voyages v on v.id=s.voyage_id join ports p on p.id=s.port_id
            where s.actual_departure_at is null and s.status not in ('DEPARTED','COMPLETED','CANCELLED')
              and v.status not in ('COMPLETED','CANCELLED') and s.scheduled_departure_at >= :start
              and exists(select 1 from vessel_assignments a where a.member_id=:actor
                and a.vessel_id=v.vessel_id and a.ended_at is null)
            order by s.scheduled_departure_at,s.id limit 1
            """, Map.of("actor", actor, "start", java.sql.Timestamp.from(today.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant())),
                (rs, n) -> new Departure(rs.getLong("voyage"), rs.getLong("stop"), rs.getLong("vessel_id"),
                    rs.getString("voyage_number"), rs.getString("name"), rs.getTimestamp("scheduled_departure_at").toInstant()));
        return rows.stream().findFirst();
    }
}
