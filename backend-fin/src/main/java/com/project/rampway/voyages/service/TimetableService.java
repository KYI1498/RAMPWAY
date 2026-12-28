package com.project.rampway.voyages.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import org.springframework.data.domain.PageImpl;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class TimetableService {
    private final NamedParameterJdbcTemplate jdbc;
    private final CustomerVoyageVisibility visibility;

    public TimetableService(NamedParameterJdbcTemplate jdbc, CustomerVoyageVisibility visibility) {
        this.jdbc = jdbc;
        this.visibility = visibility;
    }

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    public record Reference(LocalDate date, PageResponse<Detail> timetable) {}

    // 기항지가 등록된 항차 중 가장 가까운 예정일을 우선하고, 없으면 최근 운항일을 안내한다.
    public Reference reference(Integer page) {
        LocalDate today = LocalDate.now(SEOUL);
        LocalDate date = jdbc.queryForObject("""
                select coalesce(min(v.operation_date) filter (where v.operation_date >= :today),
                                max(v.operation_date))
                from voyages v where v.status <> 'CANCELLED' and v.voyage_number not like 'TEST-V74-DAILY-%'
                  and ((coalesce(v.status_reason, '') <> 'STERN_40_DEMO'
                        and v.voyage_number <> '에스트래픽호-20261230-0750')
                       or (:allowDemo = true and v.status_reason = 'STERN_40_DEMO'
                           and v.voyage_number = '에스트래픽호-20261230-0750'))
                  and exists (select 1 from voyage_stops s where s.voyage_id = v.id)
                """, java.util.Map.of("today", java.sql.Date.valueOf(today),
                        "allowDemo", visibility.allowEstrDemo()), LocalDate.class);
        return new Reference(date, date == null ? null : list(date, null, null, page));
    }

    // 실제 항차의 첫·마지막 기항지를 기존 시간표 API의 노선 필터에 사용한다.
    private static final String FILTER = """
            from voyages t join vessels v on v.id = t.vessel_id
            join lateral (select s.port_id from voyage_stops s where s.voyage_id = t.id
                          order by s.stop_order limit 1) first_stop on true
            join lateral (select s.port_id from voyage_stops s where s.voyage_id = t.id
                          order by s.stop_order desc limit 1) last_stop on true
            join ports d on d.id = first_stop.port_id
            join ports a on a.id = last_stop.port_id
            where t.scheduled_departure_at >= :start and t.scheduled_departure_at < :end
              and t.status <> 'CANCELLED' and t.voyage_number not like 'TEST-V74-DAILY-%'
              and ((coalesce(t.status_reason, '') <> 'STERN_40_DEMO'
                    and t.voyage_number <> '에스트래픽호-20261230-0750')
                   or (:allowDemo = true and t.status_reason = 'STERN_40_DEMO'
                       and t.voyage_number = '에스트래픽호-20261230-0750'))
              and (cast(:departure as bigint) is null or d.id = :departure)
              and (cast(:arrival as bigint) is null or a.id = :arrival)
            """;

    // 한국 날짜별 실제 항차를 정렬하고 해당 페이지의 기항지를 한 번에 읽는다.
    public PageResponse<Detail> list(LocalDate date, Long departure, Long arrival, Integer page) {
        var paging = ListPaging.request(page);
        var params = new MapSqlParameterSource()
                .addValue("start", date.atStartOfDay(SEOUL).toOffsetDateTime())
                .addValue("end", date.plusDays(1).atStartOfDay(SEOUL).toOffsetDateTime())
                .addValue("departure", departure).addValue("arrival", arrival)
                .addValue("allowDemo", visibility.allowEstrDemo())
                .addValue("offset", paging.getOffset()).addValue("limit", paging.getPageSize());
        long total = jdbc.queryForObject("select count(*) " + FILTER, params, Long.class);
        var rows = jdbc.query("""
                select t.id, v.id as vessel_id, v.name as vessel_name, d.id as departure_id,
                       d.name as departure_name, a.id as arrival_id, a.name as arrival_name,
                       t.scheduled_departure_at, t.scheduled_arrival_at
                """ + FILTER + "order by t.scheduled_departure_at, t.id limit :limit offset :offset", params,
                (rs, index) -> new Timetable(rs.getLong("id"), rs.getLong("vessel_id"), rs.getString("vessel_name"),
                        rs.getLong("departure_id"), rs.getString("departure_name"), rs.getLong("arrival_id"),
                        rs.getString("arrival_name"), rs.getObject("scheduled_departure_at", OffsetDateTime.class),
                        rs.getObject("scheduled_arrival_at", OffsetDateTime.class)));
        var stops = new HashMap<Long, List<Stop>>();
        if (!rows.isEmpty()) {
            jdbc.query("""
                    select s.voyage_id, p.id, p.name, s.stop_order, s.scheduled_arrival_at, s.scheduled_departure_at
                    from voyage_stops s join ports p on p.id = s.port_id
                    where s.voyage_id in (:ids) order by s.voyage_id, s.stop_order
                    """, java.util.Map.of("ids", rows.stream().map(Timetable::id).toList()), rs -> {
                stops.computeIfAbsent(rs.getLong("voyage_id"), ignored -> new ArrayList<>())
                        .add(new Stop(rs.getLong("id"), rs.getString("name"), rs.getInt("stop_order"),
                                localTime(rs.getObject("scheduled_arrival_at", OffsetDateTime.class)),
                                localTime(rs.getObject("scheduled_departure_at", OffsetDateTime.class))));
            });
        }
        var result = rows.stream().map(row -> {
            int dayOffset = Math.toIntExact(ChronoUnit.DAYS.between(date,
                    row.arrival().atZoneSameInstant(SEOUL).toLocalDate()));
            // 반복 기간 대신 단일 항차 ID와 출항 날짜를 기존 호환 필드에 담는다.
            return new Detail(row.id(), row.vesselId(), row.vesselName(), row.departureId(), row.departureName(),
                    row.arrivalId(), row.arrivalName(), localTime(row.departure()), localTime(row.arrival()),
                    dayOffset, List.of(date.getDayOfWeek()), date, date, stops.getOrDefault(row.id(), List.of()));
        }).toList();
        return PageResponse.from(new PageImpl<>(result, paging, total));
    }

    // 기점의 도착 시각과 종점의 출발 시각은 비어 있을 수 있다.
    private static LocalTime localTime(OffsetDateTime time) {
        return time == null ? null : time.atZoneSameInstant(SEOUL).toLocalTime();
    }

    private record Timetable(long id, long vesselId, String vesselName, long departureId, String departureName,
                             long arrivalId, String arrivalName, OffsetDateTime departure, OffsetDateTime arrival) {}
    public record Stop(long portId, String portName, int stopSequence, LocalTime arrivalTime, LocalTime departureTime) {}
    public record Detail(long timetableId, long vesselId, String vesselName, long departurePortId,
                         String departurePortName, long arrivalPortId, String arrivalPortName, LocalTime departureTime,
                         LocalTime arrivalTime, int arrivalDayOffset, List<java.time.DayOfWeek> operatingDays,
                         LocalDate effectiveFrom, LocalDate effectiveTo, List<Stop> stops) {}
}
