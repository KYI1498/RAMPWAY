package com.project.rampway.voyages.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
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

    public TimetableService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String MATCHING = """
            with matching as (
                select t.id from voyage_timetables t
                where t.effective_from <= :date and (t.effective_to is null or t.effective_to >= :date)
                  and :day = any(t.operating_days)
                  and not exists (select 1 from voyage_timetable_exceptions e
                                  where e.timetable_id = t.id and e.operation_date = :date)
                union
                select replacement_id from voyage_timetable_exceptions
                where operation_date = :date and replacement_id is not null
            )
            """;
    private static final String FILTER = """
            from matching m join voyage_timetables t on t.id = m.id
            where (cast(:departure as bigint) is null or t.departure_port_id = :departure)
              and (cast(:arrival as bigint) is null or t.arrival_port_id = :arrival)
            """;

    // 화면에 표시할 항구명과 기항지 정보가 포함된 시간표를 반환한다.
    public PageResponse<Detail> list(LocalDate date, Long departure, Long arrival, Integer page) {
        var paging = ListPaging.request(page);
        var params = new MapSqlParameterSource().addValue("date", date)
                .addValue("day", date.getDayOfWeek().getValue()).addValue("departure", departure)
                .addValue("arrival", arrival).addValue("offset", paging.getOffset()).addValue("limit", paging.getPageSize());
        long total = jdbc.queryForObject(MATCHING + "select count(*) " + FILTER, params, Long.class);
        var rows = jdbc.query(MATCHING + "select t.* " + FILTER
                + "order by t.departure_time, t.id limit :limit offset :offset", params, (rs, index) -> {
            long id = rs.getLong("id");
            var days = Arrays.stream((Integer[]) rs.getArray("operating_days").getArray())
                    .map(java.time.DayOfWeek::of).toList();
            return new Timetable(id, rs.getLong("vessel_id"), rs.getLong("departure_port_id"), rs.getLong("arrival_port_id"),
                    rs.getObject("departure_time", LocalTime.class), rs.getObject("arrival_time", LocalTime.class),
                    rs.getInt("arrival_day_offset"), days, rs.getObject("effective_from", LocalDate.class),
                    rs.getObject("effective_to", LocalDate.class));
        });
        var result = rows.stream().map(row -> toDetail(row)).toList();
        return PageResponse.from(new PageImpl<>(result, paging, total));
    }

    private Detail toDetail(Timetable row) {
        var names = jdbc.queryForMap("""
                select v.name as vessel_name, d.name as departure_name, a.name as arrival_name
                from vessels v cross join ports d cross join ports a
                where v.id = :vessel and d.id = :departure and a.id = :arrival
                """, java.util.Map.of("vessel", row.vesselId(), "departure", row.departurePortId(),
                "arrival", row.arrivalPortId()));
        var stops = jdbc.query("""
                select p.id, p.name, s.stop_sequence, s.arrival_time, s.departure_time
                from voyage_timetable_stops s join ports p on p.id = s.port_id
                where s.timetable_id = :id order by s.stop_sequence
                """, java.util.Map.of("id", row.timetableId()), (rs, index) -> new Stop(rs.getLong("id"),
                rs.getString("name"), rs.getInt("stop_sequence"), rs.getObject("arrival_time", LocalTime.class),
                rs.getObject("departure_time", LocalTime.class)));
        return new Detail(row.timetableId(), row.vesselId(), (String) names.get("vessel_name"),
                row.departurePortId(), (String) names.get("departure_name"), row.arrivalPortId(),
                (String) names.get("arrival_name"), row.departureTime(), row.arrivalTime(), row.arrivalDayOffset(),
                row.operatingDays(), row.effectiveFrom(), row.effectiveTo(), stops);
    }

    private record Timetable(long timetableId, long vesselId, long departurePortId, long arrivalPortId,
                             LocalTime departureTime, LocalTime arrivalTime, int arrivalDayOffset,
                             List<java.time.DayOfWeek> operatingDays, LocalDate effectiveFrom, LocalDate effectiveTo) {}
    public record Stop(long portId, String portName, int stopSequence, LocalTime arrivalTime, LocalTime departureTime) {}
    public record Detail(long timetableId, long vesselId, String vesselName, long departurePortId,
                         String departurePortName, long arrivalPortId, String arrivalPortName, LocalTime departureTime,
                         LocalTime arrivalTime, int arrivalDayOffset, List<java.time.DayOfWeek> operatingDays,
                         LocalDate effectiveFrom, LocalDate effectiveTo, List<Stop> stops) {}
}
