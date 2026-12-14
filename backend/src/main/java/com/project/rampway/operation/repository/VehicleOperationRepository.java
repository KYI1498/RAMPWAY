package com.project.rampway.operation.repository;

import com.project.rampway.operation.domain.VehicleOperation;
import com.project.rampway.operation.dto.VehicleCompletion;
import com.project.rampway.operation.dto.VehicleProgress;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;

/** 기항지별 차량을 조회하고 완료 상태와 운영 이벤트를 저장합니다. */
@Repository
public class VehicleOperationRepository {
    private static final String TARGETS = """
            from reservation_vehicles rv
            join reservations r on r.id = rv.reservation_id
            """;
    private static final String AT_STOP = """
            where rv.voyage_id = :voyage and (r.boarding_stop_id = :stop or r.alighting_stop_id = :stop)
              and r.status in ('CONFIRMED', 'PARTIALLY_CANCELLED', 'COMPLETED')
              and (:plate = '' or upper(regexp_replace(rv.plate_number, '[[:space:]-]', '', 'g')) = :plate)
            """;

    private final JdbcClient jdbc;

    public VehicleOperationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public boolean canReadStop(long actor, long voyage, long stop, boolean vesselManager) {
        String assignment = vesselManager
                ? "vessel_assignments a on a.vessel_id = v.vessel_id"
                : "stop_assignments a on a.voyage_stop_id = s.id";
        return jdbc.sql("""
                select exists (
                    select 1 from voyage_stops s join voyages v on v.id = s.voyage_id
                    join %s
                    where s.id = :stop and v.id = :voyage and a.member_id = :actor and a.ended_at is null
                )
                """.formatted(assignment))
                .param("stop", stop).param("voyage", voyage).param("actor", actor).query(Boolean.class).single();
    }

    public Optional<String> plateAtStop(long voyage, long stop, long logId) {
        return plateAtStop(voyage, stop, logId, null);
    }

    public Optional<String> plateAtStop(long voyage, long stop, long logId, Long vehicleId) {
        return jdbc.sql("""
                select coalesce(corrected_plate_number, plate_number) from plate_logs
                where id = :id and voyage_id = :voyage and voyage_stop_id = :stop
                    and (status = 'SUCCESS' or corrected_plate_number is not null)
                    and nullif(btrim(coalesce(corrected_plate_number, plate_number)), '') is not null
                    and (:vehicle is null or reservation_vehicle_id is null or reservation_vehicle_id = :vehicle)
                """).param("id", logId).param("voyage", voyage).param("stop", stop)
                .param("vehicle", vehicleId, java.sql.Types.BIGINT).query(String.class).optional();
    }

    public enum VehicleQueue { ALL, CHECK_IN_PENDING, VERIFICATION_PENDING }

    public Page<BookingProgress> bookings(long voyage, long stop, Pageable page) {
        String scope = """
                from reservations r where r.voyage_id = :voyage and :stop in (r.boarding_stop_id, r.alighting_stop_id)
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                """;
        long total = jdbc.sql("select count(*) " + scope).param("voyage", voyage).param("stop", stop)
                .query(Long.class).single();
        var content = jdbc.sql("""
                select r.id, r.reservation_number, r.booker_type, r.booker_name, r.status,
                    r.boarding_stop_id, r.alighting_stop_id,
                    (select count(*) from passengers p where p.reservation_id = r.id and p.status <> 'CANCELLED'),
                    (select count(*) from reservation_vehicles rv where rv.reservation_id = r.id and rv.status <> 'CANCELLED')
                """ + scope + " order by r.id limit :size offset :offset")
                .param("voyage", voyage).param("stop", stop).param("size", page.getPageSize()).param("offset", page.getOffset())
                .query((row, index) -> new BookingProgress(row.getLong(1), row.getString(2), row.getString(3), row.getString(4),
                        row.getString(5), row.getLong(6), row.getLong(7), row.getLong(8), row.getLong(9))).list();
        return new PageImpl<>(content, page, total);
    }

    public record BookingProgress(long reservationId, String reservationNumber, String bookerType, String bookerName,
                                  String status, long boardingStopId, long alightingStopId, long passengerCount, long vehicleCount) {}

    public Page<VehicleProgress> progress(long voyage, long stop, String plate, VehicleQueue queue, Pageable page) {
        String filter = AT_STOP + switch (queue) {
            case ALL -> "";
            case CHECK_IN_PENDING -> " and r.boarding_stop_id = :stop and rv.status = 'RESERVED'";
            case VERIFICATION_PENDING -> " and r.boarding_stop_id = :stop and rv.status = 'CHECKED_IN' and rv.actual_weight_kg is null";
        };
        long count = jdbc.sql("select count(*) " + TARGETS + filter)
                .param("voyage", voyage).param("stop", stop).param("plate", plate).query(Long.class).single();
        var content = jdbc.sql("""
                select rv.id, r.id as reservation_id, r.reservation_number, r.boarding_stop_id, r.alighting_stop_id,
                       rv.plate_number, rv.vehicle_type, rv.status, rv.yard_state, rv.scale_code, rv.actual_weight_kg,
                       rv.checked_in_at, rv.loaded_at, rv.unloaded_at, vp.loading_order, vp.unloading_order,
                       vp.vessel_deck_id, vp.x_mm, vp.y_mm, vp.rotation_deg
                """ + TARGETS + """
                left join placement_plans pp on pp.voyage_stop_id = :stop and pp.status = 'APPROVED'
                left join vehicle_placements vp on vp.placement_plan_id = pp.id and vp.reservation_vehicle_id = rv.id
                """ + filter + " order by rv.id limit :size offset :offset")
                .param("voyage", voyage).param("stop", stop).param("plate", plate).param("size", page.getPageSize())
                .param("offset", page.getOffset()).query((row, number) -> new VehicleProgress(
                        row.getLong("id"), row.getLong("reservation_id"), row.getString("reservation_number"),
                        row.getLong("boarding_stop_id"), row.getLong("alighting_stop_id"), row.getString("plate_number"),
                        row.getString("vehicle_type"), row.getString("status"), row.getString("yard_state"),
                        row.getString("scale_code"), row.getBigDecimal("actual_weight_kg"),
                        row.getObject("checked_in_at", OffsetDateTime.class), row.getObject("loaded_at", OffsetDateTime.class),
                        row.getObject("unloaded_at", OffsetDateTime.class), row.getObject("loading_order", Integer.class),
                        row.getObject("unloading_order", Integer.class), row.getObject("vessel_deck_id", Long.class),
                        row.getObject("x_mm", Integer.class), row.getObject("y_mm", Integer.class),
                        row.getObject("rotation_deg", Integer.class))).list();
        return new PageImpl<>(content, page, count);
    }

    public Optional<VehicleTarget> lockTarget(long actor, long vehicle) {
        return findAssignedTarget(actor, vehicle, true);
    }

    public Optional<VehicleTarget> findAssignedTarget(long actor, long vehicle, boolean lock) {
        return jdbc.sql("""
                select rv.voyage_id, rv.status, rv.actual_weight_kg, rv.yard_state,
                       r.status as reservation_status, v.status as voyage_status, r.boarding_stop_id, r.alighting_stop_id
                """ + TARGETS + """
                join voyages v on v.id = rv.voyage_id
                join vessel_assignments a on a.vessel_id = v.vessel_id
                where rv.id = :vehicle and a.member_id = :actor and a.ended_at is null
                """ + (lock ? " for update of rv, r for share of v, a" : ""))
                .param("actor", actor).param("vehicle", vehicle).query((row, number) -> new VehicleTarget(
                row.getLong("voyage_id"), row.getString("status"), row.getString("reservation_status"),
                row.getString("voyage_status"), row.getLong("boarding_stop_id"), row.getLong("alighting_stop_id"),
                row.getBigDecimal("actual_weight_kg"), row.getString("yard_state"))).optional();
    }

    public Stop lockStop(long id) {
        return jdbc.sql("""
                select status, boarding_allowed, alighting_allowed,
                       actual_arrival_at is not null and actual_departure_at is null and not exists (
                           select 1 from voyage_stops later where later.voyage_id = current_stop.voyage_id
                               and later.stop_order > current_stop.stop_order and later.actual_arrival_at is not null
                       ) as alongside
                from voyage_stops current_stop where id = :id for share
                """).param("id", id).query((row, number) -> new Stop(row.getString("status"),
                row.getBoolean("boarding_allowed"), row.getBoolean("alighting_allowed"), row.getBoolean("alongside"))).single();
    }

    public Optional<Long> approvedPlan(long stop, long vehicle) {
        return jdbc.sql("""
                select pp.id from placement_plans pp
                join vehicle_placements vp on vp.placement_plan_id = pp.id
                where pp.voyage_stop_id = :stop and pp.status = 'APPROVED' and vp.reservation_vehicle_id = :vehicle
                for share of pp, vp
                """).param("stop", stop).param("vehicle", vehicle).query(Long.class).optional();
    }

    public Optional<RecordedEvent> eventByKey(String key) {
        return jdbc.sql("""
                select id, reservation_vehicle_id, voyage_id, voyage_stop_id, actor_id, event_type, occurred_at
                from vehicle_events where idempotency_key = :key
                """).param("key", key).query((row, number) -> {
                    String event = row.getString("event_type");
                    String status = switch (event) {
                        case "LOAD" -> "LOADED";
                        case "UNLOAD" -> "UNLOADED";
                        default -> null;
                    };
                    return new RecordedEvent(row.getLong("actor_id"), event, new VehicleCompletion(row.getLong("id"),
                            row.getLong("reservation_vehicle_id"), row.getLong("voyage_id"), row.getLong("voyage_stop_id"),
                            status, row.getObject("occurred_at", OffsetDateTime.class)));
                }).optional();
    }

    public Optional<VehicleCompletion> record(VehicleOperation operation, long actor, long vehicle, long voyage,
                                              long stop, Long plan, String key, String previousStatus) {
        return jdbc.sql("""
                insert into vehicle_events (reservation_vehicle_id, voyage_id, voyage_stop_id, actor_id,
                                            event_type, placement_plan_id, idempotency_key, occurred_at, details)
                values (:vehicle, :voyage, :stop, :actor, :event, :plan, :key, clock_timestamp(),
                        jsonb_build_object('previousStatus', cast(:previous as text), 'status', cast(:status as text)))
                on conflict (idempotency_key) do nothing
                returning id, occurred_at
                """).param("vehicle", vehicle).param("voyage", voyage).param("stop", stop).param("actor", actor)
                .param("event", operation.name()).param("plan", plan, java.sql.Types.BIGINT).param("key", key)
                .param("previous", previousStatus).param("status", operation.completedStatus)
                .query((row, number) -> new VehicleCompletion(row.getLong("id"), vehicle, voyage, stop,
                        operation.completedStatus, row.getObject("occurred_at", OffsetDateTime.class))).optional();
    }

    public void update(VehicleOperation operation, VehicleCompletion event) {
        String changes = switch (operation) {
            case LOAD -> """
                    loaded_at = :at, yard_state = case when yard_state is not null then 'LEFT' end, yard_space_code = null,
                    actual_position = (select jsonb_build_object('deckId',vp.vessel_deck_id,'xMm',vp.x_mm,'yMm',vp.y_mm,
                            'rotationDeg',vp.rotation_deg)
                        from vehicle_events e join vehicle_placements vp on vp.placement_plan_id = e.placement_plan_id
                            and vp.reservation_vehicle_id = e.reservation_vehicle_id where e.id = :event)
                    """;
            case UNLOAD -> "unloaded_at = :at, actual_position = null";
        };
        var statement = jdbc.sql("update reservation_vehicles set status = :status, updated_at = :at, " + changes + " where id = :id")
                .param("status", event.status()).param("at", event.occurredAt())
                .param("id", event.reservationVehicleId());
        if (operation == VehicleOperation.LOAD) {
            statement.param("event", event.eventId());
        }
        statement.update();
    }

    public record VehicleTarget(long voyageId, String status, String reservationStatus, String voyageStatus,
                                long boardingStopId, long alightingStopId, BigDecimal actualWeightKg, String yardState) {}

    public record Stop(String status, boolean boardingAllowed, boolean alightingAllowed, boolean alongside) {}

    public record RecordedEvent(long actorId, String eventType, VehicleCompletion completion) {}
}
