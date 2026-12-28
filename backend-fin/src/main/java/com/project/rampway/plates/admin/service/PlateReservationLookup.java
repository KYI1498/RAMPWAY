package com.project.rampway.plates.admin.service;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.security.AdminRole;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;

/** Read-only reservation lookup restricted to the operator's assigned scope. */
@Service
public class PlateReservationLookup {
    private final AdminScopeService scopes;
    private final NamedParameterJdbcTemplate jdbc;

    public PlateReservationLookup(AdminScopeService scopes, NamedParameterJdbcTemplate jdbc) {
        this.scopes = scopes;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> incheonContext(long actor) {
        var role = scopes.role(actor);
        if (role != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        var ids = scopes.read(actor, role).voyageStopIds();
        if (ids.isEmpty()) return Map.of();
        var rows = jdbc.queryForList("""
            select s.id as "stopId" from voyage_stops s
            join ports p on p.id = s.port_id join voyages v on v.id = s.voyage_id
            where s.id in (:ids) and p.name in ('인천', '인천항')
              and v.status in ('SCHEDULED','BOARDING','DELAYED')
            order by abs(v.operation_date - (now() at time zone 'Asia/Seoul')::date), s.id
            limit 1
            """, Map.of("ids", ids));
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> incheonVoyages(long actor, java.time.LocalDate date) {
        var role = scopes.role(actor);
        if (role != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        var ids = scopes.read(actor, role).voyageStopIds();
        if (ids.isEmpty()) return List.of();
        return jdbc.queryForList("""
            select s.id as "stopId", v.id as "voyageId", v.voyage_number as "voyageNumber",
                   v.scheduled_departure_at as "departureAt", ship.name as "vesselName", p.name as "portName", p.id as "portId"
            from voyage_stops s join ports p on p.id = s.port_id
            join voyages v on v.id = s.voyage_id join vessels ship on ship.id = v.vessel_id
            where s.id in (:ids) and p.name in ('인천','인천항') and v.operation_date = :date
              and v.status in ('SCHEDULED','BOARDING','DELAYED','SAILING')
            order by v.scheduled_departure_at, v.id
            """, Map.of("ids", ids, "date", date));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> find(long actor, long stop, String plate, boolean entryOnly) {
        scopes.requireStop(actor, stop, false);
        if (entryOnly) {
            scopes.requireStop(actor, stop, true);
            var allowed = jdbc.queryForObject("""
                select count(*) from voyage_stops s join ports p on p.id = s.port_id
                where s.id = :stop and p.name in ('인천','인천항')
                """, Map.of("stop", stop), Integer.class);
            if (allowed == null || allowed == 0)
                throw AdminScopeService.forbidden();
        }
        var role = scopes.role(actor);
        var scope = scopes.read(actor, role);
        String normalized = plate == null ? "" : plate.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
        if (normalized.isBlank() || normalized.length() > 30) return List.of();
        return jdbc.queryForList("""
            select distinct rv.id as "reservationVehicleId", r.reservation_number as "reservationNumber",
                   rv.vehicle_type as "vehicleType", v.id as "voyageId", v.voyage_number as "voyageNumber",
                   v.operation_date as "operationDate", s.name as "vesselName",
                   r.booking_channel as "bookingChannel", r.status as "reservationStatus",
                   bp.name as "boardingPortName", ap.name as "alightingPortName"
            from reservation_vehicles rv
            join reservations r on r.id = rv.reservation_id
            join voyages v on v.id = r.voyage_id
            join vessels s on s.id = v.vessel_id
            join voyage_stops b on b.id = r.boarding_stop_id
            join voyage_stops a on a.id = r.alighting_stop_id
            join ports bp on bp.id = b.port_id join ports ap on ap.id = a.port_id
            where upper(regexp_replace(rv.plate_number, '[[:space:]-]', '', 'g')) = :plate
              and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
              and rv.status not in ('CANCELLED','NO_SHOW')
              and (not :entryOnly or b.id = :stop)
              and (:super or (:field and (b.port_id = (select port_id from voyage_stops where id = :stop)
                    or a.port_id = (select port_id from voyage_stops where id = :stop)))
                or (:vessel and v.vessel_id in (:vessels)))
            order by "operationDate" desc, "voyageId" desc
            limit 10
            """, Map.of("plate", normalized, "stop", stop, "entryOnly", entryOnly,
                "super", role == AdminRole.SUPER_ADMIN, "field", role == AdminRole.FIELD_MANAGER,
                "vessel", role == AdminRole.VESSEL_MANAGER,
                "vessels", scope.vesselIds().isEmpty() ? List.of(-1L) : scope.vesselIds()));
    }
}
