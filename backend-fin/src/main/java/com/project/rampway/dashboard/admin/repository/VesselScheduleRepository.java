package com.project.rampway.dashboard.admin.repository;

import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

// 담당 선박 범위에서 날짜와 기항지에 맞는 운항 및 예약 수를 집계한다.
@Repository
public class VesselScheduleRepository {
    private final NamedParameterJdbcTemplate db;
    public VesselScheduleRepository(NamedParameterJdbcTemplate db) { this.db = db; }

    public record Row(long voyageId, long vesselId, String vesselName, String voyageNumber,
                      String route, String segment, String status, long passengers, long vehicles) {}
    public record Port(long id, String name) {}
    public record Totals(long voyages, long vessels, long sailingVessels, long passengers, long vehicles) {}
    public record Schedule(LocalDate date, Long portId, Totals totals, List<Row> rows,
                           List<Port> ports, int page, int size, long totalPages) {}

    private static final String SCOPE = """
        with scoped as (
          select v.id,v.vessel_id,v.voyage_number,v.status
          from voyages v
          where v.operation_date=:day and exists (
            select 1 from vessel_assignments a where a.member_id=:actor
              and a.vessel_id=v.vessel_id and a.ended_at is null)
        ), selected as (
          select v.* from scoped v where cast(:port as bigint) is null or exists (
            select 1 from voyage_stops s where s.voyage_id=v.id and s.port_id=cast(:port as bigint))
        )
        """;

    private Map<String, Object> params(long actor, LocalDate day, Long port) {
        var p = new HashMap<String, Object>();
        p.put("actor", actor); p.put("day", java.sql.Date.valueOf(day)); p.put("port", port);
        return p;
    }

    // 예약 건수와 여객·차량 수를 각각 집계해 조인으로 인한 중복을 방지한다.
    private static final String COUNTS = """
        , bookings as (
          select r.id,r.voyage_id from reservations r join selected v on v.id=r.voyage_id
          where r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
        ), people as (
          select b.voyage_id,count(*) n from bookings b join passengers p on p.reservation_id=b.id
          where p.status in ('RESERVED','BOARDED','ALIGHTED','NO_SHOW') group by b.voyage_id
        ), cars as (
          select b.voyage_id,count(*) n from bookings b join reservation_vehicles c on c.reservation_id=b.id
          where c.status in ('RESERVED','CHECKED_IN','LOADED','UNLOADED','NO_SHOW') group by b.voyage_id
        )
        """;

    public Schedule schedule(long actor, LocalDate day, Long port, int page, int size) {
        var p = params(actor, day, port);
        var totals = db.queryForObject(SCOPE + COUNTS + """
            select count(*) voyages,count(distinct vessel_id) vessels,
              count(distinct vessel_id) filter(where status = 'SAILING') sailing,
              coalesce(sum(people.n),0) passengers,coalesce(sum(cars.n),0) vehicles
            from selected v left join people on people.voyage_id=v.id left join cars on cars.voyage_id=v.id
            """, p, (rs, n) -> new Totals(rs.getLong("voyages"), rs.getLong("vessels"),
                rs.getLong("sailing"), rs.getLong("passengers"), rs.getLong("vehicles")));
        var ports = db.query(SCOPE + """
            select distinct p.id,p.name from scoped v join voyage_stops s on s.voyage_id=v.id
            join ports p on p.id=s.port_id order by p.name,p.id
            """, p, (rs, n) -> new Port(rs.getLong("id"), rs.getString("name")));
        p.put("limit", size); p.put("offset", (long) page * size);
        var rows = db.query(SCOPE + COUNTS + """
            select v.id,v.vessel_id,h.name,v.voyage_number,v.status,
              route.names,cur.name current_name,nxt.name next_name,prev.name previous_name,
              coalesce(people.n,0) passengers,coalesce(cars.n,0) vehicles
            from selected v join vessels h on h.id=v.vessel_id
            left join people on people.voyage_id=v.id left join cars on cars.voyage_id=v.id
            left join lateral (
              select string_agg(p.name,' → ' order by s.stop_order) names
              from voyage_stops s join ports p on p.id=s.port_id where s.voyage_id=v.id
            ) route on true
            left join lateral (
              select p.name from voyage_stops s join ports p on p.id=s.port_id
              where s.voyage_id=v.id and s.actual_arrival_at is not null and s.actual_departure_at is null
                and s.status not in ('COMPLETED','CANCELLED') order by s.stop_order limit 1
            ) cur on true
            left join lateral (
              select p.name from voyage_stops s join ports p on p.id=s.port_id
              where s.voyage_id=v.id and s.actual_arrival_at is null and s.status not in ('COMPLETED','CANCELLED')
              order by s.stop_order limit 1
            ) nxt on true
            left join lateral (
              select p.name from voyage_stops s join ports p on p.id=s.port_id
              where s.voyage_id=v.id and s.actual_departure_at is not null
              order by s.stop_order desc limit 1
            ) prev on true
            order by v.id limit :limit offset :offset
            """, p, (rs, n) -> {
                String current = rs.getString("current_name"), next = rs.getString("next_name");
                String previous = rs.getString("previous_name");
                String segment = current != null ? current + (next != null ? " · 다음 " + next : "")
                    : previous != null && next != null ? previous + " → " + next
                    : next != null ? "다음 " + next : "—";
                return new Row(rs.getLong("id"), rs.getLong("vessel_id"), rs.getString("name"),
                    rs.getString("voyage_number"), rs.getString("names"), segment, rs.getString("status"),
                    rs.getLong("passengers"), rs.getLong("vehicles"));
            });
        return new Schedule(day, port, totals, rows, ports, page, size, (totals.voyages() + size - 1) / size);
    }
}
