package com.project.rampway.operation.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.operation.repository.VehicleOperationRepository;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.List;

/** 담당 선박의 여객 승하선과 적재 차량의 위치·이력을 관리합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ShipOperationsService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RampwayMemberRepository members;
    private final VehicleOperationRepository vehicles;

    public ShipOperationsService(JdbcClient jdbc, ObjectMapper json, RampwayMemberRepository members,
                                 VehicleOperationRepository vehicles) {
        this.jdbc = jdbc;
        this.json = json;
        this.members = members;
        this.vehicles = vehicles;
    }

    public AdminPage<PassengerProgress> passengers(long actor, long voyage, long stop, PassengerQueue queue, int page, int size) {
        boolean vesselManager = passengerOperator(actor, false) == MemberRole.VESSEL_MANAGER;
        if (!vehicles.canReadStop(actor, voyage, stop, vesselManager)) {
            throw missing();
        }
        String source = """
                from passengers p join reservations r on r.id = p.reservation_id
                join voyage_stops s on s.id = :stop
                where r.voyage_id = :voyage and (:stop in (r.boarding_stop_id, r.alighting_stop_id))
                  and r.status in ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                """ + switch (queue) {
            case ALL -> "";
            case AWAITING_BOARDING -> """
                     and r.boarding_stop_id = :stop and p.status = 'RESERVED' and s.actual_departure_at is null
                     and s.status not in ('DEPARTED','COMPLETED')
                    """;
            case NO_SHOW -> """
                     and r.boarding_stop_id = :stop and (p.status = 'NO_SHOW' or (p.status = 'RESERVED'
                         and (s.actual_departure_at is not null or s.status in ('DEPARTED','COMPLETED'))))
                    """;
            case BOARDED -> " and r.boarding_stop_id = :stop and p.status in ('BOARDED','ALIGHTED')";
        };
        long total = jdbc.sql("select count(*) " + source).param("voyage", voyage)
                .param("stop", stop).query(Long.class).single();
        var rows = jdbc.sql("""
                select p.id, r.id, r.reservation_number, p.name, p.ticket_number, p.status,
                    r.boarding_stop_id, r.alighting_stop_id, p.boarded_at, p.alighted_at
                """ + source + " order by p.id limit :size offset :offset")
                .param("voyage", voyage).param("stop", stop).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> new PassengerProgress(row.getLong(1), row.getLong(2), row.getString(3),
                        row.getString(4), row.getString(5), row.getString(6), row.getLong(7), row.getLong(8),
                        row.getObject(9, OffsetDateTime.class), row.getObject(10, OffsetDateTime.class))).list();
        return new AdminPage<>(rows, page, size, total, (int) Math.ceil((double) total / size));
    }

    public enum PassengerQueue { ALL, AWAITING_BOARDING, NO_SHOW, BOARDED }

    /** 승하선 가능 상태를 확인한 뒤 여객 상태와 이벤트를 같은 트랜잭션에 저장합니다. */
    @Transactional
    public OperationEvent changePassenger(long actor, long passengerId, long stop, boolean boarding) {
        MemberRole role = passengerOperator(actor, true);
        var passenger = passenger(actor, passengerId, stop, role, true);
        if (stop != (boarding ? passenger.boardingStop : passenger.alightingStop)) {
            throw conflict("WRONG_VOYAGE_STOP", "Use the passenger's reserved stop.");
        }
        String operation = boarding ? "BOARD" : "ALIGHT";
        var recorded = jdbc.sql("""
                select id, voyage_stop_id, actor_id, event_type, occurred_at from passenger_events
                where passenger_id = :id and event_type = :operation
                """).param("id", passengerId).param("operation", operation).query(this::passengerEvent).optional();
        if (recorded.isPresent()) {
            return recorded.get();
        }
        if (!List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(passenger.reservationStatus)
                || !"BOARDING".equals(passenger.voyageStatus)
                || !(boarding ? "RESERVED" : "BOARDED").equals(passenger.status)) {
            throw conflict("INVALID_PASSENGER_STATE", "The passenger cannot change state at this point.");
        }
        var stopState = vehicles.lockStop(stop);
        boolean allowed = boarding ? stopState.boardingAllowed() && "BOARDING".equals(stopState.status())
                : stopState.alightingAllowed() && List.of("ARRIVED", "BOARDING").contains(stopState.status());
        if (!stopState.alongside() || !allowed) {
            throw conflict("STOP_NOT_OPERATING", "The ship must be at a stop open to this operation.");
        }
        var event = jdbc.sql("""
                insert into passenger_events (passenger_id, reservation_id, voyage_stop_id, voyage_id,
                                              actor_id, event_type, occurred_at)
                values (:id, :reservation, :stop, :voyage, :actor, :event, clock_timestamp())
                returning id, voyage_stop_id, actor_id, event_type, occurred_at
                """).param("id", passengerId).param("reservation", passenger.reservation)
                .param("stop", stop).param("voyage", passenger.voyage).param("actor", actor).param("event", operation)
                .query(this::passengerEvent).single();
        String timestamp = boarding ? "boarded_at" : "alighted_at";
        jdbc.sql("update passengers set status = :status, " + timestamp + " = :at, updated_at = :at where id = :id")
                .param("status", boarding ? "BOARDED" : "ALIGHTED").param("at", event.occurredAt())
                .param("id", passengerId).update();
        return event;
    }

    /** 선박 관리자는 담당 선박을, 현장 관리자는 요청한 담당 기항지를 기준으로 조회합니다. */
    public List<OperationEvent> passengerEvents(long actor, long id, Long voyageStopId) {
        var role = passengerOperator(actor, false);
        boolean field = role == MemberRole.FIELD_MANAGER;
        if (field && voyageStopId == null) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "VOYAGE_STOP_REQUIRED", "조회할 기항지 ID를 입력해 주세요.");
        }
        passenger(actor, id, field ? voyageStopId : 0, role, false);
        return jdbc.sql("""
                select id, voyage_stop_id, actor_id, event_type, occurred_at from passenger_events
                where passenger_id = :id and (cast(:stop as bigint) is null or voyage_stop_id = :stop)
                order by occurred_at, id
                """).param("id", id).param("stop", field ? voyageStopId : null, java.sql.Types.BIGINT)
                .query(this::passengerEvent).list();
    }

    public AdminPage<OperationEvent> vehicleEvents(long actor, long id, int page, int size) {
        requireManager(actor, false);
        vehicles.findAssignedTarget(actor, id, false).orElseThrow(ShipOperationsService::missing);
        var total = jdbc.sql("select count(*) from vehicle_events where reservation_vehicle_id = :id")
                .param("id", id).query(Long.class).single();
        var rows = jdbc.sql("""
                select id, voyage_stop_id, actor_id, event_type, occurred_at, details from vehicle_events
                where reservation_vehicle_id = :id order by occurred_at desc, id desc limit :size offset :offset
                """).param("id", id).param("size", size).param("offset", (long) page * size)
                .query(this::vehicleEvent).list();
        return new AdminPage<>(rows, page, size, total, (int) Math.ceil((double) total / size));
    }

    public CurrentPosition position(long actor, long id) {
        requireManager(actor, false);
        vehicles.findAssignedTarget(actor, id, false).orElseThrow(ShipOperationsService::missing);
        return jdbc.sql("select actual_position from reservation_vehicles where id = :id")
                .param("id", id).query((row, index) -> new CurrentPosition(id, jsonValue(row.getString(1)))).single();
    }

    /** 현재 위치를 갱신하고 이전·이후 좌표를 운영 이벤트에 남깁니다. */
    @Transactional
    public OperationEvent recordPosition(long actor, long id, String key, PositionRequest request) {
        requireManager(actor, true);
        var target = vehicles.lockTarget(actor, id).orElseThrow(ShipOperationsService::missing);
        var position = json.createObjectNode().put("deckId", request.deckId).put("xMm", request.xMm)
                .put("yMm", request.yMm).put("rotationDeg", request.rotationDeg);
        var prior = jdbc.sql("""
                select id, voyage_stop_id, actor_id, event_type, occurred_at, details, reservation_vehicle_id
                from vehicle_events where idempotency_key = :key
                """).param("key", key).query((row, index) ->
                new RecordedPosition(row.getLong("reservation_vehicle_id"), vehicleEvent(row, index))).optional();
        if (prior.isPresent()) {
            var previous = prior.get();
            var event = previous.event;
            if (previous.vehicle == id && event.actorId == actor && event.voyageStopId == request.voyageStopId
                    && "POSITION".equals(event.eventType) && samePosition(event.details.path("position"), request)) {
                return event;
            }
            throw keyConflict();
        }
        if (!"LOADED".equals(target.status()) || !"BOARDING".equals(target.voyageStatus())
                || !vehicles.canReadStop(actor, target.voyageId(), request.voyageStopId, true)
                || !vehicles.lockStop(request.voyageStopId).alongside()) {
            throw conflict("INVALID_POSITION_STATE", "Only a loaded vehicle at the current stop can be recorded.");
        }
        boolean validDeck = jdbc.sql("""
                select exists (select 1 from vessel_decks d join voyages v on v.vessel_id = d.vessel_id
                    where v.id = :voyage and d.id = :deck and d.status = 'ACTIVE' and :x < d.length_mm and :y < d.width_mm)
                """).param("voyage", target.voyageId()).param("deck", request.deckId)
                .param("x", request.xMm).param("y", request.yMm).query(Boolean.class).single();
        if (!validDeck) {
            throw conflict("INVALID_DECK_POSITION", "The point must belong to an active deck of this vessel.");
        }
        var event = jdbc.sql("""
                insert into vehicle_events (reservation_vehicle_id, voyage_stop_id, voyage_id, actor_id,
                                            event_type, idempotency_key, occurred_at, details)
                select id, :stop, voyage_id, :actor, 'POSITION', :key, clock_timestamp(),
                       jsonb_build_object('previousPosition', actual_position, 'position', cast(:position as jsonb))
                from reservation_vehicles where id = :id
                on conflict (idempotency_key) do nothing
                returning id, voyage_stop_id, actor_id, event_type, occurred_at, details
                """).param("id", id).param("stop", request.voyageStopId).param("actor", actor)
                .param("key", key).param("position", position.toString()).query(this::vehicleEvent).optional()
                .orElseThrow(ShipOperationsService::keyConflict);
        jdbc.sql("update reservation_vehicles set actual_position = cast(:position as jsonb), updated_at = :at where id = :id")
                .param("position", position.toString()).param("at", event.occurredAt()).param("id", id).update();
        return event;
    }

    private static boolean samePosition(JsonNode saved, PositionRequest request) {
        return saved.path("deckId").asLong(-1) == request.deckId && saved.path("xMm").asInt(-1) == request.xMm
                && saved.path("yMm").asInt(-1) == request.yMm && saved.path("rotationDeg").asInt(-1) == request.rotationDeg;
    }

    private PassengerTarget passenger(long actor, long id, long stop, MemberRole role, boolean lock) {
        String assignment = role == MemberRole.VESSEL_MANAGER
                ? "join vessel_assignments a on a.vessel_id = v.vessel_id"
                : """
                    join voyage_stops s on s.id = :stop and s.voyage_id = v.id
                        and s.id in (r.boarding_stop_id, r.alighting_stop_id)
                    join stop_assignments a on a.voyage_stop_id = s.id
                    """;
        return jdbc.sql("""
                select p.status, r.id, r.voyage_id, r.status, v.status, r.boarding_stop_id, r.alighting_stop_id
                from passengers p join reservations r on r.id = p.reservation_id join voyages v on v.id = r.voyage_id
                """ + assignment + """

                where p.id = :id and a.member_id = :actor and a.ended_at is null
                """ + (lock ? " for update of p, r for share of v, a" : "")).params(role == MemberRole.FIELD_MANAGER
                        ? java.util.Map.of("id", id, "actor", actor, "stop", stop)
                        : java.util.Map.of("id", id, "actor", actor)).query((row, index) -> new PassengerTarget(
                        row.getString(1), row.getLong(2), row.getLong(3), row.getString(4), row.getString(5),
                        row.getLong(6), row.getLong(7))).optional().orElseThrow(ShipOperationsService::missing);
    }

    private MemberRole passengerOperator(long actor, boolean lock) {
        var account = lock ? members.findByIdForUpdate(actor) : members.findById(actor);
        return account
                .filter(member -> member.getStatus() == MemberStatus.ACTIVE)
                .map(member -> member.getRole())
                .filter(role -> role == MemberRole.FIELD_MANAGER || role == MemberRole.VESSEL_MANAGER)
                .orElseThrow(() -> new AdminRequestException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN",
                        "담당 범위의 여객 운영 권한이 필요합니다."));
    }

    private void requireManager(long actor, boolean lock) {
        var account = lock ? members.findByIdForUpdate(actor) : members.findById(actor);
        if (account.filter(member -> member.getStatus() == MemberStatus.ACTIVE
                && member.getRole() == MemberRole.VESSEL_MANAGER).isEmpty()) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "OPERATION_FORBIDDEN", "Vessel manager access required.");
        }
    }

    private OperationEvent passengerEvent(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new OperationEvent(row.getLong("id"), row.getLong("voyage_stop_id"), row.getLong("actor_id"),
                row.getString("event_type"), row.getObject("occurred_at", OffsetDateTime.class), null);
    }

    private OperationEvent vehicleEvent(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new OperationEvent(row.getLong("id"), row.getLong("voyage_stop_id"), row.getLong("actor_id"),
                row.getString("event_type"), row.getObject("occurred_at", OffsetDateTime.class), jsonValue(row.getString("details")));
    }

    private JsonNode jsonValue(String value) {
        return value == null ? null : json.readTree(value);
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }

    private static AdminRequestException keyConflict() {
        return conflict("IDEMPOTENCY_KEY_CONFLICT", "This request key already belongs to a different operation.");
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Assigned operation record not found.");
    }

    public record PassengerProgress(long passengerId, long reservationId, String reservationNumber, String name,
            String ticketNumber, String status, long boardingStopId, long alightingStopId,
            OffsetDateTime boardedAt, OffsetDateTime alightedAt) {}
    public record OperationEvent(long eventId, long voyageStopId, long actorId, String eventType,
                                 OffsetDateTime occurredAt, JsonNode details) {}
    public record PositionRequest(@NotNull @Positive Long voyageStopId, @NotNull @Positive Long deckId,
                                  @NotNull @PositiveOrZero Integer xMm, @NotNull @PositiveOrZero Integer yMm,
                                  @NotNull @Min(0) @Max(359) Integer rotationDeg) {}
    public record CurrentPosition(long reservationVehicleId, JsonNode actualPosition) {}
    private record PassengerTarget(String status, long reservation, long voyage, String reservationStatus,
                                   String voyageStatus, long boardingStop, long alightingStop) {}
    private record RecordedPosition(long vehicle, OperationEvent event) {}
}
