package com.project.rampway.dashboard.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.dashboard.dto.DashboardStatistics;
import com.project.rampway.dashboard.repository.DashboardStatisticsRepository;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.util.List;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** 관리자 역할과 활성 담당 배정에 맞는 대시보드 집계를 조회합니다. */
@Service
@Transactional(readOnly = true)
public class AdminDashboardService {
    private static final String ONBOARD = "p.status = 'BOARDED'";
    private static final String LOADED = "rv.status = 'LOADED'";
    private static final String OPEN_STOP = """
            and s.actual_departure_at is null and s.status not in ('DEPARTED','COMPLETED','CANCELLED')
            """;
    private static final String WAITING_PASSENGER = "p.status = 'RESERVED' " + OPEN_STOP;
    private static final String WAITING_VEHICLE = "rv.status in ('RESERVED','CHECKED_IN') " + OPEN_STOP;
    private static final String OCCUPANCY_BOOKINGS = """
            join voyage_stops s on s.id = r.boarding_stop_id
            where r.voyage_id = %s and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
            """;
    private final RampwayMemberRepository members;
    private final JdbcClient jdbc;
    private final DashboardStatisticsRepository statistics;
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");

    public AdminDashboardService(RampwayMemberRepository members, JdbcClient jdbc,
                                 DashboardStatisticsRepository statistics) {
        this.members = members;
        this.jdbc = jdbc;
        this.statistics = statistics;
    }

    public DashboardSummary summary(long actor) {
        var role = members.findById(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(member -> member.getRole()).orElseThrow(AdminDashboardService::forbidden);
        if (role == MemberRole.SUPER_ADMIN) {
            var counts = jdbc.sql("""
                    select (select count(*) from members where status = 'ACTIVE'),
                        (select count(*) from vessel_assignments where ended_at is null),
                        (select count(*) from stop_assignments where ended_at is null),
                        (select count(*) from voyages where status in ('BOARDING','SAILING','DELAYED')),
                        (select count(*) from members where status = 'ACTIVE' and role = 'VESSEL_MANAGER'),
                        (select count(*) from members where status = 'ACTIVE' and role = 'FIELD_MANAGER'),
                        (select count(*) from vessels where status = 'ACTIVE'),
                        (select count(*) from ports where status = 'ACTIVE'),
                        (select count(*) from voyages where status = 'SCHEDULED')
                    """).query((row, index) -> new SystemCounts(row.getLong(1), row.getLong(2),
                            row.getLong(3), row.getLong(4), row.getLong(5), row.getLong(6), row.getLong(7),
                            row.getLong(8), row.getLong(9))).single();
            return new DashboardSummary(role, counts, List.of(), statistics.totals());
        }
        if (role != MemberRole.FIELD_MANAGER && role != MemberRole.VESSEL_MANAGER) {
            throw forbidden();
        }
        return new DashboardSummary(role, null, stopCounts(actor, role), null);
    }

    private List<StopCounts> stopCounts(long actor, MemberRole role) {
        String assignment = role == MemberRole.FIELD_MANAGER
                ? "join stop_assignments a on a.voyage_stop_id = s.id"
                : "join vessel_assignments a on a.vessel_id = v.vessel_id";
        return jdbc.sql("""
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
    }

    public FieldSummary fieldSummary(long actor, LocalDate date) {
        members.findById(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE
                && member.getRole() == MemberRole.FIELD_MANAGER).orElseThrow(AdminDashboardService::forbidden);
        LocalDate day = date == null ? LocalDate.now(KOREA) : date;
        var stops = jdbc.sql("""
                select v.id, s.id, p.name, v.voyage_number, s.status, s.scheduled_departure_at, s.actual_departure_at,
                    c.reserved, c.checked_in, c.loaded, c.unloaded, c.verification_pending,
                    people.awaiting_boarding, people.no_show, people.boarded
                from stop_assignments a join voyage_stops s on s.id = a.voyage_stop_id
                join voyages v on v.id = s.voyage_id join ports p on p.id = s.port_id
                cross join lateral (
                    select count(*) filter (where rv.status = 'RESERVED') as reserved,
                        count(*) filter (where rv.status = 'CHECKED_IN') as checked_in,
                        count(*) filter (where rv.status = 'LOADED') as loaded,
                        count(*) filter (where rv.status = 'UNLOADED') as unloaded,
                        count(*) filter (where rv.status = 'CHECKED_IN' and rv.actual_weight_kg is null) as verification_pending
                    from reservations r join reservation_vehicles rv on rv.reservation_id = r.id
                    where r.boarding_stop_id = s.id and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                ) c
                cross join lateral (
                    select count(*) filter (where person.status = 'RESERVED' and s.actual_departure_at is null
                            and s.status not in ('DEPARTED','COMPLETED')) as awaiting_boarding,
                        count(*) filter (where person.status = 'NO_SHOW' or (person.status = 'RESERVED'
                            and (s.actual_departure_at is not null or s.status in ('DEPARTED','COMPLETED')))) as no_show,
                        count(*) filter (where person.status in ('BOARDED','ALIGHTED')) as boarded
                    from reservations r join passengers person on person.reservation_id = r.id
                    where r.boarding_stop_id = s.id and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                ) people
                where a.member_id = :actor and a.ended_at is null and s.boarding_allowed
                    and s.scheduled_departure_at >= :start and s.scheduled_departure_at < :end
                    and s.status <> 'CANCELLED' and v.status <> 'CANCELLED'
                order by s.scheduled_departure_at, s.id
                """).param("actor", actor).param("start", day.atStartOfDay(KOREA).toOffsetDateTime())
                .param("end", day.plusDays(1).atStartOfDay(KOREA).toOffsetDateTime())
                .query((row, index) -> new FieldStop(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4),
                        row.getString(5), row.getObject(6, OffsetDateTime.class), row.getObject(7, OffsetDateTime.class),
                        row.getLong(8), row.getLong(9), row.getLong(10), row.getLong(11), row.getLong(12),
                        row.getLong(13), row.getLong(14), row.getLong(15))).list();
        var counts = new FieldCounts(stops.size(), stops.stream().mapToLong(FieldStop::reserved).sum(),
                stops.stream().mapToLong(FieldStop::vehicleVerificationPending).sum(),
                stops.stream().mapToLong(FieldStop::awaitingBoarding).sum(),
                stops.stream().mapToLong(FieldStop::noShow).sum(), stops.stream().mapToLong(FieldStop::boarded).sum());
        return new FieldSummary(MemberRole.FIELD_MANAGER, day, KOREA.getId(), counts, stops);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public VesselSummary vesselSummary(long actor, LocalDate date) {
        members.findById(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE
                && member.getRole() == MemberRole.VESSEL_MANAGER).orElseThrow(AdminDashboardService::forbidden);
        LocalDate today = LocalDate.now(KOREA);
        LocalDate day = date == null ? today : date;
        var schedule = jdbc.sql("""
                select v.id, ship.id, ship.name, v.voyage_number, v.status,
                    v.scheduled_departure_at, v.scheduled_arrival_at, ship.max_passengers, ship.max_vehicles,
                    people.onboard, people.waiting, cars.loaded, cars.waiting
                from vessel_assignments a join vessels ship on ship.id = a.vessel_id
                join voyages v on v.vessel_id = ship.id
                cross join lateral (
                    select count(*) filter (where %s) as onboard, count(*) filter (where %s) as waiting
                    from reservations r join passengers p on p.reservation_id = r.id
                    %s
                ) people
                cross join lateral (
                    select count(*) filter (where %s) as loaded, count(*) filter (where %s) as waiting
                    from reservations r join reservation_vehicles rv on rv.reservation_id = r.id
                    %s
                ) cars
                where a.member_id = :actor and a.ended_at is null and v.operation_date = :day
                order by v.scheduled_departure_at, v.id
                """.formatted(ONBOARD, WAITING_PASSENGER, OCCUPANCY_BOOKINGS.formatted("v.id"),
                        LOADED, WAITING_VEHICLE, OCCUPANCY_BOOKINGS.formatted("v.id"))).param("actor", actor).param("day", day)
                .query((row, index) -> new VesselVoyage(row.getLong(1), row.getLong(2), row.getString(3), row.getString(4),
                        row.getString(5), row.getObject(6, OffsetDateTime.class), row.getObject(7, OffsetDateTime.class),
                        row.getInt(8), row.getInt(9), row.getLong(10), row.getLong(11), row.getLong(12), row.getLong(13))).list();
        var next = jdbc.sql("""
                select v.id, s.id, v.vessel_id, v.voyage_number, p.name, s.scheduled_departure_at
                from vessel_assignments a join voyages v on v.vessel_id = a.vessel_id
                join voyage_stops s on s.voyage_id = v.id join ports p on p.id = s.port_id
                where a.member_id = :actor and a.ended_at is null and v.status not in ('COMPLETED','CANCELLED')
                    and s.status not in ('DEPARTED','COMPLETED','CANCELLED') and s.actual_departure_at is null
                    and s.scheduled_departure_at >= :start
                order by s.scheduled_departure_at, s.id limit 1
                """).param("actor", actor).param("start", today.atStartOfDay(KOREA).toOffsetDateTime())
                .query((row, index) -> new NextDeparture(row.getLong(1), row.getLong(2), row.getLong(3),
                        row.getString(4), row.getString(5), row.getObject(6, OffsetDateTime.class))).optional().orElse(null);
        return new VesselSummary(MemberRole.VESSEL_MANAGER, null, stopCounts(actor, MemberRole.VESSEL_MANAGER),
                day, KOREA.getId(), schedule, next);
    }

    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public AdminPage<OccupancyItem> vesselOccupancy(long actor, long voyage, Occupancy category, int page, int size) {
        boolean assigned = jdbc.sql("""
                select exists (select from vessel_assignments a join voyages v on v.vessel_id = a.vessel_id
                    join members m on m.id = a.member_id where v.id = :voyage and m.id = :actor
                      and a.ended_at is null and m.role = 'VESSEL_MANAGER' and m.status = 'ACTIVE')
                """).param("voyage", voyage).param("actor", actor).query(Boolean.class).single();
        if (!assigned) throw forbidden();
        String source = category.passenger ? " join passengers p on p.reservation_id = r.id "
                : " join reservation_vehicles rv on rv.reservation_id = r.id ";
        String filter = " from reservations r " + source + OCCUPANCY_BOOKINGS.formatted(":voyage") + " and (" + category.condition + ")";
        String fields = category.passenger ? "p.id, p.name, p.status" : "rv.id, rv.plate_number, rv.status";
        long total = jdbc.sql("select count(*)" + filter).param("voyage", voyage).query(Long.class).single();
        var content = jdbc.sql("select " + fields + ", r.id, r.reservation_number, r.boarding_stop_id, r.alighting_stop_id"
                        + filter + " order by 1 limit :size offset :offset")
                .param("voyage", voyage).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new OccupancyItem(row.getLong(1), row.getString(2), row.getString(3), row.getLong(4),
                        row.getString(5), row.getLong(6), row.getLong(7))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.min(Integer.MAX_VALUE, (total + size - 1) / size));
    }

    private static AdminRequestException forbidden() {
        return new AdminRequestException(HttpStatus.FORBIDDEN, "DASHBOARD_FORBIDDEN", "Manager access required.");
    }

    public record DashboardSummary(MemberRole role, SystemCounts system, List<StopCounts> stops,
                                   @JsonInclude(JsonInclude.Include.NON_NULL) DashboardStatistics statistics) {}
    public record SystemCounts(long activeMembers, long vesselAssignments, long stopAssignments, long activeVoyages,
                               long activeVesselManagers, long activeFieldManagers, long activeVessels, long activePorts,
                               long scheduledVoyages) {}
    public record StopCounts(long voyageId, long voyageStopId, String portName, String voyageNumber, String stopStatus,
                             long reserved, long checkedIn, long loaded, long unloaded) {}
    public record FieldSummary(MemberRole role, LocalDate date, String timezone, FieldCounts counts, List<FieldStop> stops) {}
    public record FieldCounts(long departures, long checkInPending, long vehicleVerificationPending,
                              long awaitingBoarding, long noShow, long boarded) {}
    public record FieldStop(long voyageId, long voyageStopId, String portName, String voyageNumber, String stopStatus,
                            OffsetDateTime scheduledDepartureAt, OffsetDateTime actualDepartureAt, long reserved,
                            long checkedIn, long loaded, long unloaded, long vehicleVerificationPending,
                            long awaitingBoarding, long noShow, long boarded) {}
    public record VesselSummary(MemberRole role, SystemCounts system, List<StopCounts> stops, LocalDate date, String timezone,
                                List<VesselVoyage> voyages, NextDeparture nextDeparture) {}
    public record VesselVoyage(long voyageId, long vesselId, String vesselName, String voyageNumber, String status,
                               OffsetDateTime scheduledDepartureAt, OffsetDateTime scheduledArrivalAt,
                               int passengerCapacity, int vehicleCapacity, long boardedPassengers, long waitingPassengers,
                               long loadedVehicles, long waitingVehicles) {}
    public record NextDeparture(long voyageId, long voyageStopId, long vesselId, String voyageNumber, String portName,
                                OffsetDateTime scheduledDepartureAt) {}
    public enum Occupancy {
        BOARDED_PASSENGERS(true, ONBOARD), WAITING_PASSENGERS(true, WAITING_PASSENGER),
        LOADED_VEHICLES(false, LOADED), WAITING_VEHICLES(false, WAITING_VEHICLE);

        private final boolean passenger;
        private final String condition;

        Occupancy(boolean passenger, String condition) {
            this.passenger = passenger;
            this.condition = condition;
        }
    }

    public record OccupancyItem(long id, String nameOrPlateNumber, String status, long reservationId,
                                String reservationNumber, long boardingStopId, long alightingStopId) {}
}
