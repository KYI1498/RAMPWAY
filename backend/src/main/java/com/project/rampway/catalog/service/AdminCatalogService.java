package com.project.rampway.catalog.service;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.service.AdminOperationAudit;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalTime;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 선박·갑판·항구·운항편 기준정보와 예정 기항지를 관리합니다. */
@Service
public class AdminCatalogService {
    private record Resource(String table, String parent, Set<String> fields) {}
    private static final Map<String, Resource> RESOURCES = Map.of(
            "vessels", new Resource("vessels", null, Set.of("vesselCode", "name", "registrationNumber",
                    "vesselType", "operatorName", "lengthMm", "widthMm", "grossTonnage", "maxPassengers", "maxVehicles",
                    "maxVehicleWeightKg", "maxTotalLoadKg", "description", "imageUrl", "status", "onlineWeightRatio")),
            "ports", new Resource("ports", null, Set.of("portCode", "name", "address", "latitude", "longitude",
                    "phoneNumber", "description", "status")),
            "voyages", new Resource("voyages", null, Set.of("vesselId", "voyageNumber", "operationDate",
                    "scheduledDepartureAt", "scheduledArrivalAt", "scheduleId")),
            "sailing-schedules", new Resource("sailing_schedules_records", null, Set.of("vesselId", "effectiveFrom",
                    "effectiveTo", "daysOfWeek", "stops")),
            "vessel-fares", new Resource("vessel_fares_records", null, Set.of("vesselId", "departurePortId",
                    "arrivalPortId", "effectiveFrom", "effectiveTo", "fareType", "category",
                    "loadCondition", "baseFare", "perTonFare", "fuelSurcharge", "fuelSurchargeUnit",
                    "lashingFee", "lashingFeeUnit", "status")),
            "vehicle-models", new Resource("vehicle_models", null, Set.of("manufacturer", "modelName",
                    "modelYear", "trimName", "vehicleType", "lengthMm", "widthMm", "heightMm",
                    "curbWeightKg", "maxWeightKg", "seatCount", "source")),
            "fares", new Resource("fares", null, Set.of("departurePortId", "arrivalPortId",
                    "fareType", "category", "amount", "status")),
            "decks", new Resource("vessel_decks", "vessel_id", Set.of("deckName", "deckLevel", "lengthMm",
                    "widthMm", "heightMm", "maxWeightKg", "layoutData", "status")));
    private static final Resource STOP = new Resource("voyage_stops", "voyage_id", Set.of("portId",
            "scheduledArrivalAt", "scheduledDepartureAt", "boardingAllowed", "alightingAllowed",
            "reservationDeadlineAt", "boardingDeadlineAt"));

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final AdminOperationAudit audit;

    public AdminCatalogService(JdbcClient jdbc, ObjectMapper json, AdminOperationAudit audit) {
        this.jdbc = jdbc;
        this.json = json;
        this.audit = audit;
    }

    public void requireDeckRead(long actor, long vessel) {
        boolean allowed = jdbc.sql("""
                select exists(select 1 from members m where m.id = :actor and m.status = 'ACTIVE'
                    and (m.role = 'SUPER_ADMIN' or (m.role = 'VESSEL_MANAGER' and exists (
                        select 1 from vessel_assignments a where a.member_id = m.id and a.vessel_id = :vessel and a.ended_at is null))))
                """).param("actor", actor).param("vessel", vessel).query(Boolean.class).single();
        if (!allowed) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "DECK_ACCESS_FORBIDDEN", "Vessel assignment required.");
        }
    }

    @Transactional(readOnly = true)
    public AdminPage<JsonNode> list(String kind, Long parent, int page, int size) {
        Resource resource = RESOURCES.get(kind);
        String from = " from " + resource.table + " t" + parentFilter(resource);
        long total = query("select count(*)" + from, parent).query(Long.class).single();
        var content = query("select " + projection(resource) + from + " order by t.id limit :size offset :offset", parent)
                .param("size", size).param("offset", (long) page * size)
                .query((row, index) -> convert(row.getString(1))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    /** 같은 읽기 스냅샷에서 선박·적용일 조건에 맞는 목록과 건수를 계산합니다. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<JsonNode> listOperatingCatalog(String kind, Long vesselId, LocalDate effectiveOn,
                                                     int page, int size) {
        var resource = RESOURCES.get(kind);
        String from = " from " + resource.table + """
                 t where (cast(:vessel as bigint) is null or t.vessel_id = :vessel)
                     and (cast(:date as date) is null or :date between t.effective_from and t.effective_to)
                """;
        long total = jdbc.sql("select count(*)" + from).param("vessel", vesselId).param("date", effectiveOn)
                .query(Long.class).single();
        var content = jdbc.sql("select to_jsonb(t)" + from + " order by t.id limit :limit offset :offset")
                .param("vessel", vesselId).param("date", effectiveOn).param("limit", size)
                .param("offset", (long) page * size).query((row, index) -> convert(row.getString(1))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    /** 시간표 기항지를 검증하고 기존 기준정보 쓰기 경로로 저장합니다. */
    @Transactional
    public JsonNode writeOperatingCatalog(String kind, Long id, JsonNode body) {
        if ("sailing-schedules".equals(kind) && body.has("stops")) {
            var copy = (ObjectNode) body.deepCopy();
            validateScheduleStops(copy.get("stops"));
            body = copy;
        }
        try {
            return mutate(RESOURCES.get(kind), null, id, body, null);
        } catch (org.springframework.dao.DataIntegrityViolationException failure) {
            throw invalid("Invalid operating catalog fields or referenced record.");
        }
    }

    @Transactional(readOnly = true)
    public JsonNode detail(String kind, Long parent, long id) {
        Resource resource = RESOURCES.get(kind);
        return query("select " + projection(resource) + " from " + resource.table + " t"
                + parentFilter(resource) + (parent == null ? " where " : " and ") + "t.id = :id", parent)
                .param("id", id).query((row, index) -> convert(row.getString(1))).optional()
                .orElseThrow(AdminCatalogService::missing);
    }

    @Transactional
    public JsonNode write(String kind, Long parent, Long id, JsonNode body) {
        Resource resource = RESOURCES.get(kind);
        if ("voyages".equals(kind) && id != null) {
            lockScheduledVoyage(id);
        }
        return mutate(resource, parent, id, body, null);
    }

    @Transactional
    public JsonNode writeVoyage(long actor, Long id, JsonNode body) {
        if (id != null) lockScheduledVoyage(id);
        var before = id == null ? json.createObjectNode() : detail("voyages", null, id);
        // 신규 연결과 선박 변경을 검증합니다. 연결된 항차의 날짜 예외는 항차에만 저장합니다.
        if (body.hasNonNull("scheduleId") || (body.has("vesselId") && before.hasNonNull("scheduleId"))) {
            validateVoyageSchedule(body, before);
        }
        var after = mutate(RESOURCES.get("voyages"), null, id, body, null);
        if (!before.equals(after)) {
            audit.record(actor, AdminOperationAudit.Target.VOYAGE, after.path("id").asLong(),
                    id == null ? "VOYAGE_CREATED" : "VOYAGE_UPDATED", before, after);
        }
        return after;
    }

    @Transactional(readOnly = true)
    public List<JsonNode> stops(long voyage) {
        return jdbc.sql("select to_jsonb(s) - 'deadline_overrides' from voyage_stops s where voyage_id = :voyage order by stop_order")
                .param("voyage", voyage).query((row, index) -> convert(row.getString(1))).list();
    }

    @Transactional(readOnly = true)
    public List<JsonNode> segments(long voyage) {
        return jdbc.sql("select to_jsonb(s) from voyage_segments s where voyage_id = :voyage order by segment_order")
                .param("voyage", voyage).query((row, index) -> convert(row.getString(1))).list();
    }

    @Transactional
    public List<JsonNode> configure(long actor, long voyage, JsonNode body) {
        lockScheduledVoyage(voyage);
        if (!body.isArray() || body.size() < 2 || body.size() > 100) {
            throw invalid("Provide two to one hundred ordered stops.");
        }
        var before = stops(voyage);
        jdbc.sql("delete from voyage_segments where voyage_id = :voyage").param("voyage", voyage).update();
        jdbc.sql("delete from voyage_stops where voyage_id = :voyage").param("voyage", voyage).update();
        for (int index = 0; index < body.size(); index++) {
            mutate(STOP, voyage, null, body.get(index), index + 1);
        }
        jdbc.sql("""
                insert into voyage_segments (voyage_id, departure_stop_id, arrival_stop_id, segment_order)
                select a.voyage_id, a.id, b.id, a.stop_order from voyage_stops a
                join voyage_stops b on b.voyage_id = a.voyage_id and b.stop_order = a.stop_order + 1
                where a.voyage_id = :voyage
                """).param("voyage", voyage).update();
        var after = stops(voyage);
        // 기항 순서 변경은 항차 헤더의 출도착 시간이 그대로여도 일정 변경으로 기록합니다.
        jdbc.sql("update voyages set schedule_changed_at = clock_timestamp(), updated_at = clock_timestamp() where id = :id")
                .param("id", voyage).update();
        audit.record(actor, AdminOperationAudit.Target.VOYAGE, voyage, "VOYAGE_STOPS_CHANGED",
                Map.of("stops", before), Map.of("stops", after));
        return after;
    }

    /** 부분 수정의 미입력 값을 기존 항차에서 보완하고 저장 중 템플릿 변경을 막습니다. */
    private void validateVoyageSchedule(JsonNode body, JsonNode existing) {
        var schedule = body.has("scheduleId") ? body.get("scheduleId") : existing.get("scheduleId");
        if (schedule.isNull()) return;
        var vessel = body.has("vesselId") ? body.get("vesselId") : existing.path("vesselId");
        var date = body.has("operationDate") ? body.get("operationDate") : existing.path("operationDate");
        if (!schedule.isIntegralNumber() || !vessel.isIntegralNumber() || !date.isString()) {
            throw invalid("A scheduled voyage requires a scheduleId, vesselId and operationDate.");
        }
        LocalDate operationDate;
        try {
            operationDate = LocalDate.parse(date.asText());
        } catch (DateTimeParseException failure) {
            throw invalid("Provide operationDate in YYYY-MM-DD format.");
        }
        jdbc.sql("select id from vessels where id = :id for share")
                .param("id", vessel.asLong()).query(Long.class).optional();
        boolean valid = jdbc.sql("""
                select vessel_id = :vessel and :date between effective_from and effective_to and :day = any(days_of_week)
                from sailing_schedules_records where id = :id
                """).param("id", schedule.asLong()).param("vessel", vessel.asLong()).param("date", operationDate)
                .param("day", operationDate.getDayOfWeek().name().substring(0, 3)).query(Boolean.class)
                .optional().orElse(false);
        if (!valid) throw invalid("The schedule must apply to this vessel and operation date.");
    }

    /** 배열 순서를 기항 순서로 저장하고 자정을 넘는 기항도 시간 순서대로 검사합니다. */
    private void validateScheduleStops(JsonNode stops) {
        if (!stops.isArray() || stops.size() < 2 || stops.size() > 100) {
            throw invalid("Provide two to one hundred ordered schedule stops.");
        }
        long previous = -1;
        for (int index = 0; index < stops.size(); index++) {
            var stop = stops.get(index);
            var port = stop.path("portId");
            if (!port.isIntegralNumber() || !port.canConvertToLong()
                    || !jdbc.sql("select exists (select 1 from ports where id = :id)")
                    .param("id", port.asLong()).query(Boolean.class).single()) {
                throw invalid("Every schedule stop must reference an existing port.");
            }
            if (index > 0 || stop.hasNonNull("arrivalTime")) {
                previous = scheduleTime(stop, "arrivalTime", "arrivalDayOffset", previous);
            }
            if (index < stops.size() - 1 || stop.hasNonNull("departureTime")) {
                previous = scheduleTime(stop, "departureTime", "departureDayOffset", previous);
            }
            ((ObjectNode) stop).put("stopOrder", index + 1);
        }
    }

    /** 현지 시각에 출항일 기준 일자 오프셋을 더해 앞 기항 시각과 비교합니다. */
    private static long scheduleTime(JsonNode stop, String timeField, String offsetField, long previous) {
        var offset = stop.path(offsetField);
        if (!offset.isMissingNode() && (!offset.isIntegralNumber() || !offset.canConvertToInt() || offset.asInt() < 0)) {
            throw invalid("Schedule day offsets must be nonnegative integers.");
        }
        try {
            long time = (long) offset.asInt(0) * 86400 + LocalTime.parse(stop.path(timeField).asText()).toSecondOfDay();
            if (time >= previous) return time;
        } catch (DateTimeParseException failure) {
            throw invalid("Provide local arrival and departure times in chronological order.");
        }
        throw invalid("Schedule stops must be in chronological order.");
    }

    private void lockScheduledVoyage(long id) {
        String status = jdbc.sql("select status from voyages where id = :id for update")
                .param("id", id).query(String.class).optional().orElseThrow(AdminCatalogService::missing);
        if (!"SCHEDULED".equals(status)) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "VOYAGE_ALREADY_STARTED", "The voyage schedule is locked.");
        }
    }

    private JsonNode mutate(Resource resource, Long parent, Long id, JsonNode body, Integer order) {
        if (!body.isObject() || body.isEmpty()) {
            throw invalid("Provide an object with writable fields.");
        }
        ObjectNode values = json.createObjectNode();
        for (var field : body.properties()) {
            if (!resource.fields.contains(field.getKey())) {
                throw invalid("Unknown or read-only field: " + field.getKey());
            }
            values.set(snake(field.getKey()), field.getValue());
        }
        if (parent != null && id == null) {
            values.put(resource.parent, parent);
        }
        if (order != null) {
            values.put("stop_order", order);
        }
        List<String> columns = new ArrayList<>();
        values.propertyNames().forEach(columns::add);
        String valuesSql = "jsonb_populate_record(null::" + resource.table + ", cast(:body as jsonb)) src";
        String statement = id == null
                ? "insert into " + resource.table + " as t (" + String.join(", ", columns) + ") select "
                    + columns.stream().map(column -> "src." + column).collect(Collectors.joining(", ")) + " from " + valuesSql
                : "update " + resource.table + " t set " + columns.stream()
                    .map(column -> column + " = src." + column).collect(Collectors.joining(", "))
                    + ", updated_at = clock_timestamp() from " + valuesSql + " where t.id = :id"
                    + (parent == null ? "" : " and t." + resource.parent + " = :parent");
        var query = jdbc.sql(statement + " returning " + projection(resource)).param("body", values.toString());
        if (id != null) {
            query.param("id", id);
            if (parent != null) {
                query.param("parent", parent);
            }
        }
        return query.query((row, index) -> convert(row.getString(1))).optional().orElseThrow(AdminCatalogService::missing);
    }

    private JdbcClient.StatementSpec query(String sql, Long parent) {
        var query = jdbc.sql(sql);
        return parent == null ? query : query.param("parent", parent);
    }

    private static String projection(Resource resource) {
        return "to_jsonb(t)" + ("ports".equals(resource.table) ? " - 'equipment_config'" : "");
    }

    private static String parentFilter(Resource resource) {
        return resource.parent == null ? "" : " where t." + resource.parent + " = :parent";
    }

    private JsonNode convert(String value) {
        ObjectNode result = json.createObjectNode();
        for (var field : json.readTree(value).properties()) {
            StringBuilder key = new StringBuilder();
            for (String part : field.getKey().split("_")) {
                key.append(key.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            result.set(key.toString(), field.getValue());
        }
        return result;
    }

    private static String snake(String value) {
        return value.replaceAll("([A-Z])", "_$1").toLowerCase(java.util.Locale.ROOT);
    }

    private static AdminRequestException invalid(String message) {
        return new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_CATALOG_INPUT", message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "Resource not found.");
    }
}
