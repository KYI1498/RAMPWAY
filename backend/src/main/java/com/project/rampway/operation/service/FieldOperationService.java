package com.project.rampway.operation.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import com.project.rampway.operation.repository.VehicleOperationRepository;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

/** 담당 기항지의 차량 접수·계근·대기장 처리와 운영 이력을 관리합니다. */
@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class FieldOperationService {
    private static final String ACTIVE_BOOKING = "r.status in ('CONFIRMED','PARTIALLY_CANCELLED')";
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RampwayMemberRepository members;
    private final VehicleOperationRepository vehicles;

    public FieldOperationService(JdbcClient jdbc, ObjectMapper json, RampwayMemberRepository members,
                                 VehicleOperationRepository vehicles) {
        this.jdbc = jdbc;
        this.json = json;
        this.members = members;
        this.vehicles = vehicles;
    }

    /** 담당 범위와 차량 상태를 잠근 뒤 차량 변경과 운영 이벤트를 함께 기록합니다. */
    @Transactional
    public Event perform(long actor, long vehicle, String key, Action action, VehicleRequest request) {
        requireFieldManager(actor);
        var target = lockVehicle(actor, vehicle, request.voyageStopId);
        var details = json.createObjectNode();
        if (request.code != null) details.put("code", request.code);
        if (request.plateLogId != null) details.put("plateLogId", request.plateLogId);
        var recorded = jdbc.sql("""
                select id, reservation_vehicle_id, voyage_stop_id, actor_id, event_type,
                    measured_weight_kg, occurred_at, details from vehicle_events where idempotency_key = :key
                """).param("key", key).query(this::event).optional();
        if (recorded.isPresent()) {
            var event = recorded.get();
            boolean sameWeight = event.measuredWeightKg == null ? request.weightKg == null
                    : request.weightKg != null && event.measuredWeightKg.compareTo(request.weightKg) == 0;
            var savedPlate = event.details.get("plateLogId");
            var savedCode = event.details.get("code");
            boolean sameDetails = Objects.equals(request.plateLogId, savedPlate == null ? null : savedPlate.asLong())
                    && Objects.equals(request.code, savedCode == null ? null : savedCode.asString());
            if (event.vehicleId == vehicle && event.voyageStopId == request.voyageStopId
                    && event.actorId == actor && action.name().equals(event.eventType)
                    && sameWeight && sameDetails) {
                return event;
            }
            throw keyConflict();
        }
        requireOpen(target);
        validate(action, request);
        if (request.plateLogId != null) {
            String recognized = vehicles.plateAtStop(target.voyage, request.voyageStopId, request.plateLogId, vehicle)
                    .orElseThrow(FieldOperationService::missing);
            require(normalizePlate(recognized).equals(normalizePlate(target.plateNumber)),
                    "인식한 번호판이 예약 차량과 일치하지 않습니다.");
        }
        String changes = changes(action, vehicle, target, request);
        var event = jdbc.sql("""
                insert into vehicle_events (reservation_vehicle_id, voyage_stop_id, voyage_id, actor_id, event_type,
                    measured_weight_kg, idempotency_key, occurred_at, details, plate_log_id)
                values (:vehicle, :stop, :voyage, :actor, :event, :weight, :key,
                        clock_timestamp(), cast(:details as jsonb), :plateLog)
                on conflict do nothing
                returning id, reservation_vehicle_id, voyage_stop_id, actor_id, event_type,
                    measured_weight_kg, occurred_at, details
                """).param("vehicle", vehicle).param("stop", request.voyageStopId).param("voyage", target.voyage)
                .param("actor", actor).param("event", action.name()).param("weight", request.weightKg, java.sql.Types.NUMERIC)
                .param("key", key).param("details", details.toString())
                .param("plateLog", request.plateLogId, java.sql.Types.BIGINT).query(this::event).optional()
                .orElseThrow(() -> conflict("FIELD_EVENT_CONFLICT", "이미 같은 요청 키를 사용했거나 처리한 차량입니다."));
        var update = jdbc.sql("update reservation_vehicles set " + changes + ", updated_at = :at where id = :id")
                .param("at", event.occurredAt).param("id", vehicle);
        if (action == Action.WEIGH) update.param("weight", request.weightKg);
        if (action == Action.SCALE_ASSIGN) update.param("code", request.code);
        update.update();
        return event;
    }

    /** 대기장 상태와 장비 점유 여부를 검사해 자리를 배정하거나 해제합니다. */
    @Transactional
    public YardVehicle assignYardSpace(long actor, long vehicle, long stop, String code) {
        requireFieldManager(actor);
        var target = lockVehicle(actor, vehicle, stop);
        requireOpen(target);
        require("WAITING".equals(target.yardState), "Only a vehicle in the yard can be assigned a space.");
        if (code != null) {
            requireAvailableEquipment(target.port, vehicle, "yardSpaces", "yard_space_code", code);
        }
        return jdbc.sql("""
                update reservation_vehicles set yard_space_code = :code, updated_at = clock_timestamp()
                where id = :id returning id, plate_number, status, yard_state, yard_space_code, scale_code, actual_weight_kg
                """).param("id", vehicle).param("code", code, java.sql.Types.VARCHAR)
                .query(this::yardVehicle).single();
    }

    /** 담당 기항지의 대기·일시 출차 차량과 현장 장비 코드를 조회합니다. */
    public YardSummary yard(long actor, long stop, int page, int size) {
        requireFieldManager(actor, false);
        long port = assignedPort(actor, stop);
        String rows = """
                from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                where r.boarding_stop_id = :stop and rv.yard_state in ('WAITING','TEMP_EXIT') and
                """ + ACTIVE_BOOKING;
        long total = jdbc.sql("select count(*) " + rows).param("stop", stop).query(Long.class).single();
        var content = jdbc.sql("""
                select rv.id, rv.plate_number, rv.status, rv.yard_state, rv.yard_space_code,
                    rv.scale_code, rv.actual_weight_kg
                """ + rows + " order by rv.id limit :size offset :offset")
                .param("stop", stop).param("size", size).param("offset", (long) page * size)
                .query(this::yardVehicle).list();
        var config = equipment(port, false);
        return new YardSummary(stop, port, codes(config, "yardSpaces"), codes(config, "scales"),
                new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size)));
    }

    /** 차량이 선택 기항지의 선적·하선 대상인지 확인하고 해당 기항지의 이력만 반환합니다. */
    public AdminPage<Event> vehicleEvents(long actor, long vehicle, long stop, int page, int size) {
        requireFieldManager(actor, false);
        assignedPort(actor, stop);
        boolean belongs = jdbc.sql("""
                select exists(select 1 from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                    where rv.id = :id and :stop in (r.boarding_stop_id, r.alighting_stop_id))
                """).param("id", vehicle).param("stop", stop).query(Boolean.class).single();
        if (!belongs) throw missing();
        String filter = " from vehicle_events where reservation_vehicle_id = :id and voyage_stop_id = :stop";
        long total = jdbc.sql("select count(*)" + filter).param("id", vehicle).param("stop", stop).query(Long.class).single();
        var content = jdbc.sql("""
                select id, reservation_vehicle_id, voyage_stop_id, actor_id, event_type,
                    measured_weight_kg, occurred_at, details
                """ + filter + " order by occurred_at desc, id desc limit :size offset :offset")
                .param("id", vehicle).param("stop", stop).param("size", size).param("offset", (long) page * size)
                .query(this::event).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    @Transactional
    public ResidentStatus resident(long actor, long id, long stop, boolean verified) {
        requireFieldManager(actor);
        assignedPort(actor, stop);
        var booking = jdbc.sql("""
                select r.status, r.resident_verified_at, r.resident_verified_by,
                    s.actual_departure_at is null and s.status not in ('DEPARTED','COMPLETED','CANCELLED') as open,
                    v.status in ('SCHEDULED','BOARDING','DELAYED') as voyage_open
                from reservations r join voyage_stops s on s.id = r.boarding_stop_id join voyages v on v.id = r.voyage_id
                where r.id = :id and s.id = :stop for update of r for share of s,v
                """).param("id", id).param("stop", stop).query((row, index) ->
                new ResidentBooking(row.getString(1), row.getObject(2, OffsetDateTime.class),
                        row.getObject(3, Long.class), row.getBoolean(4) && row.getBoolean(5)))
                .optional().orElseThrow(FieldOperationService::missing);
        require(booking.open && List.of("CONFIRMED","PARTIALLY_CANCELLED").contains(booking.status),
                "Resident verification requires an active reservation at the assigned boarding stop.");
        if (verified == (booking.verifiedAt != null)) {
            return new ResidentStatus(id, booking.verifiedAt, booking.verifiedBy);
        }
        return jdbc.sql("""
                update reservations set resident_verified_at = case when :verified then clock_timestamp() end,
                    resident_verified_by = case when :verified then cast(:actor as bigint) end,
                    updated_at = clock_timestamp()
                where id = :id returning resident_verified_at, resident_verified_by
                """).param("verified", verified).param("actor", actor).param("id", id)
                .query((row, index) -> new ResidentStatus(id, row.getObject(1, OffsetDateTime.class),
                        row.getObject(2, Long.class))).single();
    }

    private String changes(Action action, long vehicle, Target target, VehicleRequest request) {
        boolean reserved = "RESERVED".equals(target.status);
        boolean checkedIn = "CHECKED_IN".equals(target.status);
        boolean waiting = "WAITING".equals(target.yardState);
        boolean outside = "TEMP_EXIT".equals(target.yardState);
        return switch (action) {
            case CHECK_IN -> {
                require(reserved && !outside, "현장에 있는 접수 대상 예약 차량만 접수할 수 있습니다.");
                yield "status = 'CHECKED_IN', checked_in_at = :at";
            }
            case WEIGH -> {
                require(checkedIn && !outside, "현장에 있는 접수 완료 차량만 계근할 수 있습니다.");
                require(request.weightKg.compareTo(target.weightLimit) <= 0, "실측 중량이 선박의 차량 중량 한도를 초과합니다.");
                yield "actual_weight_kg = :weight";
            }
            case YARD_ENTRY -> {
                require((reserved || checkedIn) && target.yardState == null, "The vehicle is already registered in the yard.");
                yield "yard_state = 'WAITING'";
            }
            case YARD_EXIT -> {
                require((reserved || checkedIn) && waiting, "Only a waiting vehicle can temporarily leave the yard.");
                yield "yard_state = 'TEMP_EXIT', yard_space_code = null, scale_code = null";
            }
            case REENTRY -> {
                require((reserved || checkedIn) && outside, "The vehicle is not temporarily outside the yard.");
                yield "yard_state = 'WAITING'";
            }
            case SCALE_ASSIGN -> {
                require(checkedIn && !outside, "The vehicle must be checked in and on site.");
                requireAvailableEquipment(target.port, vehicle, "scales", "scale_code", request.code);
                yield "scale_code = :code";
            }
            case SCALE_RELEASE -> {
                require(checkedIn && target.scaleCode != null, "There is no active scale assignment to release.");
                yield "scale_code = null";
            }
        };
    }

    private void requireAvailableEquipment(long port, long vehicle, String group, String column, String code) {
        // Lock the port before reading occupancy so assignments at the same port cannot race.
        if (!codes(equipment(port, true), group).contains(code)) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "UNKNOWN_EQUIPMENT", "Equipment is not configured at this port.");
        }
        boolean occupied = jdbc.sql("""
                select exists(select 1 from reservation_vehicles rv
                    join reservations r on r.id = rv.reservation_id join voyage_stops s on s.id = r.boarding_stop_id
                    where s.port_id = :port and rv.id <> :id
                        and rv.status in ('RESERVED','CHECKED_IN') and
                """ + ACTIVE_BOOKING + " and rv." + column + " = :code)")
                .param("port", port).param("id", vehicle).param("code", code).query(Boolean.class).single();
        if (occupied) {
            throw conflict("EQUIPMENT_ALREADY_ASSIGNED", "The requested equipment is already assigned.");
        }
    }

    private JsonNode equipment(long port, boolean lock) {
        return jdbc.sql("select equipment_config from ports where id = :id" + (lock ? " for update" : ""))
                .param("id", port).query((row, i) -> json.readTree(row.getString(1))).optional()
                .orElseThrow(FieldOperationService::missing);
    }

    private static List<String> codes(JsonNode equipment, String field) {
        var group = equipment.path(field);
        if (!group.isObject()) return List.of();
        return group.propertyNames().stream().sorted().toList();
    }

    private Target lockVehicle(long actor, long vehicle, long stop) {
        assignedPort(actor, stop);
        return jdbc.sql("""
                select rv.status, rv.yard_state, rv.scale_code, r.status, v.status, v.id, s.port_id, vs.max_vehicle_weight_kg,
                    s.boarding_allowed and s.actual_departure_at is null
                        and s.status not in ('DEPARTED','COMPLETED','CANCELLED') as open, rv.plate_number
                from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                join voyages v on v.id = r.voyage_id join vessels vs on vs.id = v.vessel_id
                join voyage_stops s on s.id = r.boarding_stop_id where rv.id = :id and s.id = :stop
                for update of rv,r for share of v,s
                """).param("id", vehicle).param("stop", stop).query((row, index) -> new Target(
                    row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5),
                    row.getLong(6), row.getLong(7), row.getBigDecimal(8), row.getBoolean(9), row.getString(10))).optional()
                .orElseThrow(FieldOperationService::missing);
    }

    private long assignedPort(long actor, long stop) {
        return jdbc.sql("""
                select s.port_id from voyage_stops s join stop_assignments a on a.voyage_stop_id = s.id
                where s.id = :id and a.member_id = :actor and a.ended_at is null
                """).param("id", stop).param("actor", actor).query(Long.class).optional()
                .orElseThrow(FieldOperationService::missing);
    }

    private void requireFieldManager(long actor) {
        requireFieldManager(actor, true);
    }

    private void requireFieldManager(long actor, boolean lock) {
        var account = lock ? members.findByIdForUpdate(actor) : members.findById(actor);
        if (account.filter(member -> member.getStatus() == MemberStatus.ACTIVE
                && member.getRole() == MemberRole.FIELD_MANAGER).isEmpty()) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "FIELD_OPERATION_FORBIDDEN", "현장 관리자 권한이 필요합니다.");
        }
    }

    private static void requireOpen(Target target) {
        require(target.stopOpen && List.of("SCHEDULED","BOARDING","DELAYED").contains(target.voyageStatus)
                && List.of("CONFIRMED","PARTIALLY_CANCELLED").contains(target.reservationStatus),
                "담당 기항지에서 접수 가능한 확정 예약만 처리할 수 있습니다.");
    }

    private static void validate(Action action, VehicleRequest request) {
        if ((action == Action.WEIGH) != (request.weightKg != null)
                || (action == Action.SCALE_ASSIGN) != (request.code != null)
                || request.plateLogId != null && action != Action.CHECK_IN
                || request.code != null && (request.code.isBlank() || !request.code.equals(request.code.strip()))) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_FIELD_REQUEST", "작업에 필요한 입력 항목을 확인해 주세요.");
        }
    }

    private static String normalizePlate(String plate) {
        return plate.replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
    }

    private Event event(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Event(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4), row.getString(5),
                row.getBigDecimal(6), row.getObject(7, OffsetDateTime.class), json.readTree(row.getString(8)));
    }

    private YardVehicle yardVehicle(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new YardVehicle(row.getLong(1), row.getString(2), row.getString(3), row.getString(4),
                row.getString(5), row.getString(6), row.getBigDecimal(7));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw conflict("INVALID_FIELD_STATE", message);
    }

    private static AdminRequestException keyConflict() {
        return conflict("IDEMPOTENCY_KEY_CONFLICT", "다른 작업에 이미 사용한 요청 키입니다.");
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "담당 범위에서 작업 대상을 찾을 수 없습니다.");
    }

    public enum Action { CHECK_IN, WEIGH, YARD_ENTRY, YARD_EXIT, REENTRY, SCALE_ASSIGN, SCALE_RELEASE }
    public record VehicleRequest(@NotNull @Positive Long voyageStopId,
                                 @Positive @Digits(integer = 9, fraction = 3) BigDecimal weightKg,
                                 @Size(max = 50) String code, @Positive Long plateLogId) {}
    public record Event(long eventId, long vehicleId, long voyageStopId, long actorId, String eventType,
                        BigDecimal measuredWeightKg, OffsetDateTime occurredAt, JsonNode details) {}
    public record YardVehicle(long reservationVehicleId, String plateNumber, String status, String yardState,
                              String yardSpaceCode, String scaleCode, BigDecimal actualWeightKg) {}
    public record YardSummary(long voyageStopId, long portId, List<String> yardSpaceCodes, List<String> scaleCodes,
                              AdminPage<YardVehicle> vehicles) {}
    public record ResidentStatus(long reservationId, OffsetDateTime residentVerifiedAt, Long residentVerifiedBy) {}
    private record Target(String status, String yardState, String scaleCode, String reservationStatus,
                          String voyageStatus, long voyage, long port, BigDecimal weightLimit, boolean stopOpen,
                          String plateNumber) {}
    private record ResidentBooking(String status, OffsetDateTime verifiedAt, Long verifiedBy, boolean open) {}
}
