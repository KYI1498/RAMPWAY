package com.project.rampway.placement;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.dto.AdminPage;
import jakarta.validation.Validator;
import com.project.rampway.member.domain.MemberRole;
import com.project.rampway.member.domain.MemberStatus;
import com.project.rampway.member.repository.RampwayMemberRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 담당 선박의 차량 배치안과 추천 작업을 관리하고 승인 전 검증을 수행합니다. */
@Service
public class PlacementService {
    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final RampwayMemberRepository members;
    private final PlacementEngine engine;
    private final Validator validator;

    PlacementService(JdbcClient jdbc, ObjectMapper json, RampwayMemberRepository members,
                     PlacementEngine engine, Validator validator) {
        this.jdbc = jdbc;
        this.json = json;
        this.members = members;
        this.engine = engine;
        this.validator = validator;
    }

    public enum Mode { FINAL, VIRTUAL, REARRANGEMENT }
    public record Move(@NotNull @Positive Long reservationVehicleId, @NotNull @Positive Long deckId,
                       @NotNull @PositiveOrZero Integer xMm, @NotNull @PositiveOrZero Integer yMm,
                       @NotNull @Min(0) @Max(359) Integer rotationDeg,
                       boolean isFixed, @Positive Integer loadingOrder, @Positive Integer unloadingOrder) {}
    public record Draft(@NotNull @Positive Long voyageStopId, @NotNull Mode executionMode,
                        @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}
    public record Revision(@Positive int revision, @NotNull @Size(max = 500) List<@NotNull @Valid Move> placements) {}
    public record Decision(@Positive int revision, @Size(max = 500) String reason) {}
    private record Stop(long id, long voyage, long vessel, int order, boolean writable) {}
    private record Plan(long id, long stop, int revision, String status, Mode mode) {}

    @Transactional
    public JsonNode input(long actor, long stopId) {
        return snapshot(scope(actor, stopId));
    }

    @Transactional
    public AdminPage<JsonNode> list(long actor, long stopId, int page, int size) {
        scope(actor, stopId);
        long total = jdbc.sql("select count(*) from placement_plans where voyage_stop_id = :stop")
                .param("stop", stopId).query(Long.class).single();
        var content = jdbc.sql("""
                select to_jsonb(p) - 'input_snapshot' from placement_plans p where voyage_stop_id = :stop
                order by version desc limit :size offset :offset
                """).param("stop", stopId).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> camel(json.readTree(row.getString(1)))).list();
        return new AdminPage<>(content, page, size, total, (int) Math.ceil((double) total / size));
    }

    @Transactional
    public JsonNode detail(long actor, long id) {
        scope(actor, plan(id).stop);
        return detail(id);
    }

    @Transactional
    public JsonNode create(long actor, Draft request) {
        var stop = writable(scope(actor, request.voyageStopId));
        return detail(insert(actor, stop, request.executionMode, null, null, null, request.placements, snapshot(stop)));
    }

    @Transactional
    public JsonNode change(long actor, long id, Revision request, boolean newVersion) {
        var stop = writable(scope(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, request.revision);
        if (newVersion) {
            return detail(insert(actor, stop, current.mode, id, null, null, request.placements, snapshot(stop)));
        }
        requireDraft(current);
        jdbc.sql("delete from vehicle_placements where placement_plan_id = :id").param("id", id).update();
        saveMoves(stop, id, request.placements, true);
        jdbc.sql("""
                update placement_plans set revision = revision + 1, validation_result = null,
                    updated_at = clock_timestamp() where id = :id
                """).param("id", id).update();
        return detail(id);
    }

    @Transactional
    public JsonNode validate(long actor, long id, int revision) {
        var stop = writable(scope(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, revision);
        requireDraft(current);
        return validation(stop, id);
    }

    @Transactional
    public JsonNode decide(long actor, long id, Decision request, boolean approve) {
        var stop = writable(scope(actor, plan(id).stop));
        var current = plan(id);
        requireRevision(current, request.revision);
        requireDraft(current);
        if (approve) {
            if (current.mode == Mode.VIRTUAL) {
                throw conflict("VIRTUAL_PLACEMENT", "Virtual plans cannot be approved.");
            }
            if (!validation(stop, id).path("valid").asBoolean(false)) {
                throw conflict("PLACEMENT_INVALID", "The placement failed validation.");
            }
            jdbc.sql("""
                    update placement_plans
                    set status = 'SUPERSEDED', updated_at = now()
                    where voyage_stop_id = :stop and status = 'APPROVED'
                    """)
                    .param("stop", stop.id).update();
            jdbc.sql("""
                    update placement_plans
                    set status = 'APPROVED', approved_by = :actor, approved_at = now(), updated_at = now()
                    where id = :id
                    """)
                    .param("actor", actor).param("id", id).update();
        } else {
            if (request.reason == null || request.reason.isBlank()) {
                throw new AdminRequestException(HttpStatus.BAD_REQUEST, "REJECTION_REASON_REQUIRED", "Provide a rejection reason.");
            }
            jdbc.sql("""
                    update placement_plans set status = 'REJECTED', rejected_by = :actor, rejected_at = now(),
                        rejection_reason = :reason, updated_at = now() where id = :id
                    """).param("actor", actor).param("reason", request.reason.strip()).param("id", id).update();
        }
        return detail(id);
    }

    @Transactional
    public JsonNode recommend(long actor, long stopId, Mode mode) {
        var stop = writable(scope(actor, stopId));
        ObjectNode input = snapshot(stop);
        input.put("executionMode", mode.name());
        var result = engine.request("recommend", input).path("candidates");
        if (!result.isArray() || result.isEmpty() || result.size() > 3) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "Expected between one and three placement candidates.");
        }
        long job = jdbc.sql("""
                insert into placement_jobs (voyage_stop_id, voyage_id, requested_by, status, input_snapshot,
                    rules_version, started_at, finished_at, execution_mode)
                values (:stop, :voyage, :actor, 'SUCCEEDED', cast(:input as jsonb), 'v1', now(), now(), :mode)
                returning id
                """).param("stop", stop.id).param("voyage", stop.voyage).param("actor", actor)
                .param("input", input.toString()).param("mode", mode.name()).query(Long.class).single();
        for (int index = 0; index < result.size(); index++) {
            var placements = result.get(index).path("placements");
            if (!placements.isArray() || placements.size() > 500) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "A candidate must include a placements array.");
            }
            List<Move> moves;
            try {
                moves = json.readerForListOf(Move.class).readValue(placements);
            } catch (tools.jackson.core.JacksonException exception) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned malformed vehicle placements.");
            }
            if (moves.stream().anyMatch(move -> move == null || !validator.validate(move).isEmpty())) {
                throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                        "The engine returned out-of-range or missing placement fields.");
            }
            insert(actor, stop, mode, null, job, index + 1, moves, input);
        }
        return jobResult(job);
    }

    @Transactional
    public JsonNode job(long actor, long id, boolean includeCandidates) {
        long stop = jdbc.sql("select voyage_stop_id from placement_jobs where id = :id")
                .param("id", id).query(Long.class).optional().orElseThrow(PlacementService::missing);
        scope(actor, stop);
        return includeCandidates ? jobResult(id) : jobRow(id);
    }

    private JsonNode jobResult(long job) {
        ObjectNode result = json.createObjectNode();
        result.set("job", jobRow(job));
        var candidates = result.putArray("candidates");
        jdbc.sql("select id from placement_plans where job_id = :job order by candidate_rank")
                .param("job", job).query(Long.class).list().forEach(id -> candidates.add(detail(id)));
        return result;
    }

    private JsonNode jobRow(long job) {
        return jdbc.sql("select to_jsonb(j) from placement_jobs j where id = :id")
                .param("id", job).query((row, index) -> camel(json.readTree(row.getString(1)))).single();
    }

    private Stop scope(long actor, long stop) {
        if (members.findByIdForUpdate(actor).filter(member -> member.getStatus() == MemberStatus.ACTIVE
                && member.getRole() == MemberRole.VESSEL_MANAGER).isEmpty()) {
            throw new AdminRequestException(HttpStatus.FORBIDDEN, "PLACEMENT_FORBIDDEN", "Vessel manager access required.");
        }
        return jdbc.sql("""
                select s.id, s.voyage_id, v.vessel_id, s.stop_order,
                    s.status not in ('DEPARTED','COMPLETED','CANCELLED')
                        and v.status not in ('COMPLETED','CANCELLED') as writable
                from voyage_stops s
                join voyages v on v.id = s.voyage_id join vessel_assignments a on a.vessel_id = v.vessel_id
                where s.id = :stop and a.member_id = :actor and a.ended_at is null for update of v
                """).param("stop", stop).param("actor", actor).query((row, index) ->
                new Stop(row.getLong(1), row.getLong(2), row.getLong(3), row.getInt(4), row.getBoolean(5)))
                .optional().orElseThrow(PlacementService::missing);
    }

    private Plan plan(long id) {
        return jdbc.sql("select id, voyage_stop_id, revision, status, execution_mode from placement_plans where id = :id")
                .param("id", id).query((row, index) -> new Plan(row.getLong(1), row.getLong(2), row.getInt(3),
                        row.getString(4), Mode.valueOf(row.getString(5)))).optional().orElseThrow(PlacementService::missing);
    }

    private ObjectNode snapshot(Stop stop) {
        ObjectNode result = json.createObjectNode();
        result.put("voyageStopId", stop.id);
        result.put("voyageId", stop.voyage);
        result.put("vesselId", stop.vessel);
        result.set("vessel", jdbc.sql("select to_jsonb(v) from vessels v where id = :id")
                .param("id", stop.vessel).query((row, index) -> camel(json.readTree(row.getString(1)))).single());
        result.set("decks", rows("""
                select to_jsonb(d) from vessel_decks d
                where vessel_id = :id and status = 'ACTIVE'
                order by id
                """, stop.vessel));
        var vehicles = result.putArray("vehicles");
        jdbc.sql("""
                select jsonb_build_object('id',rv.id,'status',rv.status,'lengthMm',rv.length_mm,'widthMm',rv.width_mm,
                    'heightMm',rv.height_mm,'weightKg',coalesce(rv.actual_weight_kg,rv.weight_kg),'actualPosition',rv.actual_position,
                    'boardingStopOrder',r.boarding_stop_order,'alightingStopOrder',r.alighting_stop_order)
                from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                where rv.voyage_id = :id and r.alighting_stop_order >= :order
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                    and rv.status in ('RESERVED','CHECKED_IN','LOADED') order by rv.id
                """).param("id", stop.voyage).param("order", stop.order)
                .query((row, index) -> json.readTree(row.getString(1))).list().forEach(vehicles::add);
        return result;
    }

    private long insert(long actor, Stop stop, Mode mode, Long parent, Long job, Integer rank, List<Move> moves, JsonNode input) {
        long id = jdbc.sql("""
                insert into placement_plans (voyage_stop_id,voyage_id,vessel_id,version,previous_plan_id,plan_type,
                    job_id,candidate_rank,execution_mode,input_snapshot,created_by)
                select :stop,:voyage,:vessel,coalesce(max(version),0)+1,:parent,:type,:job,:rank,:mode,cast(:input as jsonb),:actor
                from placement_plans where voyage_stop_id = :stop returning id
                """).param("stop", stop.id).param("voyage", stop.voyage).param("vessel", stop.vessel)
                .param("type", job == null ? "MANUAL" : "AUTO")
                .param("parent", parent, java.sql.Types.BIGINT).param("job", job, java.sql.Types.BIGINT)
                .param("rank", rank, java.sql.Types.INTEGER).param("mode", mode.name())
                .param("input", input.toString()).param("actor", actor).query(Long.class).single();
        saveMoves(stop, id, moves, job == null);
        return id;
    }

    private void saveMoves(Stop stop, long id, List<Move> moves, boolean manual) {
        Set<Long> seen = new HashSet<>();
        for (Move move : moves) {
            if (move == null || move.reservationVehicleId == null || move.deckId == null || move.xMm == null
                    || move.yMm == null || move.rotationDeg == null || !seen.add(move.reservationVehicleId)) {
                throw conflict("INVALID_PLACEMENT", "Each placement needs a position and a unique vehicle.");
            }
            int inserted = jdbc.sql("""
                    insert into vehicle_placements (placement_plan_id,reservation_vehicle_id,vessel_deck_id,x_mm,y_mm,
                        rotation_deg,length_mm,width_mm,height_mm,weight_kg,loading_order,unloading_order,is_fixed,
                        is_manually_modified,voyage_id,vessel_id)
                    select :plan,rv.id,d.id,:x,:y,:rotation,rv.length_mm,rv.width_mm,rv.height_mm,
                        coalesce(rv.actual_weight_kg,rv.weight_kg),:load,:unload,:fixed,:manual,rv.voyage_id,d.vessel_id
                    from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                    join vessel_decks d on d.id = :deck and d.vessel_id = :vessel and d.status = 'ACTIVE'
                    where rv.id = :vehicle and rv.voyage_id = :voyage and r.alighting_stop_order > :order
                        and r.boarding_stop_order <= :order and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                        and rv.status in ('RESERVED','CHECKED_IN','LOADED')
                        and (rv.status <> 'LOADED' or (cast(:fixed as boolean)
                            and rv.actual_position @> jsonb_build_object('deckId',cast(:deck as bigint),'xMm',cast(:x as int),
                                   'yMm',cast(:y as int),'rotationDeg',cast(:rotation as int))))
                    """).param("plan", id).param("vehicle", move.reservationVehicleId).param("deck", move.deckId)
                    .param("vessel", stop.vessel).param("voyage", stop.voyage).param("order", stop.order)
                    .param("x", move.xMm).param("y", move.yMm).param("rotation", move.rotationDeg)
                    .param("load", move.loadingOrder, java.sql.Types.INTEGER).param("unload", move.unloadingOrder, java.sql.Types.INTEGER)
                    .param("fixed", move.isFixed).param("manual", manual).update();
            if (inserted != 1) {
                throw conflict("INVALID_PLACEMENT_TARGET", "The vehicle or deck is outside the target scope, or a loaded vehicle was moved.");
            }
        }
        jdbc.sql("""
                update placement_plans p set total_vehicle_count = totals.count, total_vehicle_weight_kg = totals.weight
                from (select count(*) as count, coalesce(sum(weight_kg),0) as weight from vehicle_placements
                    where placement_plan_id = :id) totals where p.id = :id
                """).param("id", id).update();
        jdbc.sql("delete from unplaced_vehicles where placement_plan_id = :id").param("id", id).update();
        jdbc.sql("""
                insert into unplaced_vehicles (placement_plan_id,reservation_vehicle_id,voyage_id,reason_code)
                select :id,rv.id,rv.voyage_id,'NOT_IN_PLAN' from reservation_vehicles rv
                join reservations r on r.id = rv.reservation_id
                where rv.voyage_id = :voyage and r.boarding_stop_order <= :order and r.alighting_stop_order > :order
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED') and rv.status in ('RESERVED','CHECKED_IN','LOADED')
                    and not exists(select 1 from vehicle_placements where placement_plan_id = :id and reservation_vehicle_id = rv.id)
                """).param("id", id).param("voyage", stop.voyage).param("order", stop.order).update();
    }

    private JsonNode validation(Stop stop, long id) {
        ObjectNode input = snapshot(stop);
        var draft = detail(id);
        input.set("plan", draft);
        boolean missingLoaded = jdbc.sql("""
                select exists(select 1 from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                left join vehicle_placements vp on vp.reservation_vehicle_id = rv.id and vp.placement_plan_id = :id
                where rv.voyage_id = :voyage and rv.status = 'LOADED' and r.alighting_stop_order <> :order
                    and (vp.id is null or not vp.is_fixed or rv.actual_position is null or not
                        (rv.actual_position @> jsonb_build_object('deckId',vp.vessel_deck_id,'xMm',vp.x_mm,
                            'yMm',vp.y_mm,'rotationDeg',vp.rotation_deg))))
                """).param("voyage", stop.voyage).param("id", id).param("order", stop.order).query(Boolean.class).single();
        if (missingLoaded) {
            throw conflict("LOADED_POSITION_CHANGED", "Retain all vehicles that remain on board at their recorded positions.");
        }
        JsonNode validation = engine.request("validate", input);
        if (!validation.path("valid").isBoolean()) {
            throw new AdminRequestException(HttpStatus.BAD_GATEWAY, "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "Validation must return a boolean valid field.");
        }
        jdbc.sql("update placement_plans set validation_result = cast(:result as jsonb) where id = :id")
                .param("result", validation.toString()).param("id", id).update();
        return validation;
    }

    private JsonNode detail(long id) {
        var result = (ObjectNode) jdbc.sql("select to_jsonb(p) from placement_plans p where id = :id")
                .param("id", id).query((row, index) -> camel(json.readTree(row.getString(1)))).single();
        result.set("placements", rows("""
                select to_jsonb(v) from vehicle_placements v
                where placement_plan_id = :id
                order by loading_order, id
                """, id));
        result.set("unplacedVehicles", rows("""
                select to_jsonb(v) from unplaced_vehicles v
                where placement_plan_id = :id
                order by reservation_vehicle_id
                """, id));
        return result;
    }

    private JsonNode rows(String statement, long id) {
        var result = json.createArrayNode();
        jdbc.sql(statement).param("id", id).query((row, index) -> camel(json.readTree(row.getString(1))))
                .list().forEach(result::add);
        return result;
    }

    private JsonNode camel(JsonNode value) {
        var result = json.createObjectNode();
        for (var field : value.properties()) {
            StringBuilder key = new StringBuilder();
            for (String part : field.getKey().split("_")) {
                key.append(key.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
            }
            result.set(key.toString(), field.getValue());
        }
        return result;
    }

    private static Stop writable(Stop stop) {
        if (!stop.writable) {
            throw conflict("PLACEMENT_STOP_CLOSED", "Placement plans for a departed or closed stop cannot be changed.");
        }
        return stop;
    }

    private static void requireRevision(Plan plan, int expected) {
        if (plan.revision != expected) {
            throw conflict("STALE_PLACEMENT_REVISION", "Reload the current revision and retry.");
        }
    }

    private static void requireDraft(Plan plan) {
        if (!"DRAFT".equals(plan.status)) {
            throw conflict("PLACEMENT_NOT_DRAFT", "Only draft plans can be changed, validated or reviewed.");
        }
    }

    private static AdminRequestException conflict(String code, String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(HttpStatus.NOT_FOUND, "PLACEMENT_NOT_FOUND", "Assigned placement resource not found.");
    }
}
