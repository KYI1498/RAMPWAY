package com.project.rampway.placement.repository;

<<<<<<< HEAD
import com.project.rampway.placement.entity.PlacementPlan;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

// placement_plans 영속 데이터에 접근한다.
public interface PlacementPlanRepository extends JpaRepository<PlacementPlan, Long>, JpaSpecificationExecutor<PlacementPlan> {

    // 관리자 업무에서 쓰던 검색과 잠금을 공용 저장소로 제공한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PlacementPlan e where e.id = :id")
    Optional<PlacementPlan> findByIdForUpdate(@Param("id") Long id);

    List<PlacementPlan> findByVoyageStopId(Long voyageStopId);

    Page<PlacementPlan> findByVoyageStopId(Long voyageStopId, Pageable page);

    List<PlacementPlan> findByVoyageId(Long voyageId);

    Page<PlacementPlan> findByVoyageId(Long voyageId, Pageable page);

    List<PlacementPlan> findByVesselId(Long vesselId);

    Page<PlacementPlan> findByVesselId(Long vesselId, Pageable page);

    List<PlacementPlan> findByVoyageStopIdOrderByVersionDesc(Long stop);
=======
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

/** 배치안 버전, 차량 위치, 검증 결과 및 승인 상태를 저장합니다. */
@Repository
public class PlacementPlanRepository {
    private final JdbcClient jdbc;
    private final ObjectMapper json;

    public PlacementPlanRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    public long countByStopId(long stopId) {
        return jdbc.sql("select count(*) from placement_plans where voyage_stop_id = :stop")
                .param("stop", stopId).query(Long.class).single();
    }

    public List<JsonNode> findPageByStopId(long stopId, int page, int size) {
        return jdbc.sql("""
                select to_jsonb(p) - 'input_snapshot' from placement_plans p where voyage_stop_id = :stop
                order by version desc limit :size offset :offset
                """).param("stop", stopId).param("size", size).param("offset", (long) page * size)
                .query((row, index) -> json.readTree(row.getString(1))).list();
    }

    public void deletePlacements(long id) {
        jdbc.sql("delete from vehicle_placements where placement_plan_id = :id").param("id", id).update();
    }

    public void advanceRevision(long id) {
        jdbc.sql("""
                update placement_plans set revision = revision + 1, validation_result = null,
                    updated_at = clock_timestamp() where id = :id
                """).param("id", id).update();
    }

    public void supersedeApproved(long stopId) {
        jdbc.sql("""
                    update placement_plans
                    set status = 'SUPERSEDED', updated_at = now()
                    where voyage_stop_id = :stop and status = 'APPROVED'
                    """)
                    .param("stop", stopId).update();
    }

    public void approve(long id, long actor) {
        jdbc.sql("""
                    update placement_plans
                    set status = 'APPROVED', approved_by = :actor, approved_at = now(), updated_at = now()
                    where id = :id
                    """)
                    .param("actor", actor).param("id", id).update();
    }

    public void reject(long id, long actor, String reason) {
        jdbc.sql("""
                    update placement_plans set status = 'REJECTED', rejected_by = :actor, rejected_at = now(),
                        rejection_reason = :reason, updated_at = now() where id = :id
                    """).param("actor", actor).param("reason", reason).param("id", id).update();
    }

    public List<Long> findCandidateIds(long job) {
        return jdbc.sql("select id from placement_plans where job_id = :job order by candidate_rank")
                .param("job", job).query(Long.class).list();
    }

    public Optional<PlanRow> findPlan(long id) {
        return jdbc.sql("select id, voyage_stop_id, revision, status, execution_mode from placement_plans where id = :id")
                .param("id", id).query((row, index) -> new PlanRow(row.getLong(1), row.getLong(2), row.getInt(3),
                        row.getString(4), row.getString(5))).optional();
    }

    public long insertPlan(long stopId, long voyageId, long vesselId, Long parent, Long job, Integer rank,
                           String mode, JsonNode input, long actor) {
        return jdbc.sql("""
                insert into placement_plans (voyage_stop_id,voyage_id,vessel_id,version,previous_plan_id,plan_type,
                    job_id,candidate_rank,execution_mode,input_snapshot,created_by)
                select :stop,:voyage,:vessel,coalesce(max(version),0)+1,:parent,:type,:job,:rank,:mode,cast(:input as jsonb),:actor
                from placement_plans where voyage_stop_id = :stop returning id
                """).param("stop", stopId).param("voyage", voyageId).param("vessel", vesselId)
                .param("type", job == null ? "MANUAL" : "AUTO")
                .param("parent", parent, java.sql.Types.BIGINT).param("job", job, java.sql.Types.BIGINT)
                .param("rank", rank, java.sql.Types.INTEGER).param("mode", mode)
                .param("input", input.toString()).param("actor", actor).query(Long.class).single();
    }

    public int insertPlacement(long id, long vesselId, long voyageId, int stopOrder,
                               long reservationVehicleId, long deckId, int xMm, int yMm, int rotationDeg,
                               Integer loadingOrder, Integer unloadingOrder, boolean isFixed, boolean manual) {
        return jdbc.sql("""
                    insert into vehicle_placements (placement_plan_id,reservation_vehicle_id,vessel_deck_id,x_mm,y_mm,
                        rotation_deg,length_mm,width_mm,height_mm,weight_kg,loading_order,unloading_order,is_fixed,
                        is_manually_modified,voyage_id,vessel_id)
                    select :plan,rv.id,d.id,:x,:y,:rotation,rv.length_mm,rv.width_mm,rv.height_mm,
                        coalesce(rv.actual_weight_kg,rv.weight_kg),:load,:unload,:fixed,:manual,rv.voyage_id,d.vessel_id
                    from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                    join vessel_decks d on d.id = :deck and d.vessel_id = :vessel and d.status = 'ACTIVE'
                    join placement_plans p on p.id = :plan
                    where rv.id = :vehicle and rv.voyage_id = :voyage and r.alighting_stop_order > :order
                        and r.boarding_stop_order <= :order and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                        and rv.status in ('RESERVED','CHECKED_IN','LOADED')
                        and (p.execution_mode = 'VIRTUAL' or rv.status = 'LOADED'
                            or (r.boarding_stop_order = :order and rv.status = 'CHECKED_IN'
                                and rv.actual_weight_kg is not null and rv.yard_state is distinct from 'TEMP_EXIT'))
                        and (rv.status <> 'LOADED' or (cast(:fixed as boolean)
                            and rv.actual_position @> jsonb_build_object('deckId',cast(:deck as bigint),'xMm',cast(:x as int),
                                   'yMm',cast(:y as int),'rotationDeg',cast(:rotation as int))))
                    """).param("plan", id).param("vehicle", reservationVehicleId).param("deck", deckId)
                    .param("vessel", vesselId).param("voyage", voyageId).param("order", stopOrder)
                    .param("x", xMm).param("y", yMm).param("rotation", rotationDeg)
                    .param("load", loadingOrder, java.sql.Types.INTEGER).param("unload", unloadingOrder, java.sql.Types.INTEGER)
                    .param("fixed", isFixed).param("manual", manual).update();
    }

    public void refreshTotals(long id) {
        jdbc.sql("""
                update placement_plans p set total_vehicle_count = totals.count, total_vehicle_weight_kg = totals.weight
                from (select count(*) as count, coalesce(sum(weight_kg),0) as weight from vehicle_placements
                    where placement_plan_id = :id) totals where p.id = :id
                """).param("id", id).update();
    }

    public void deleteUnplaced(long id) {
        jdbc.sql("delete from unplaced_vehicles where placement_plan_id = :id").param("id", id).update();
    }

    public void insertUnplaced(long id, long voyageId, int stopOrder) {
        jdbc.sql("""
                insert into unplaced_vehicles (placement_plan_id,reservation_vehicle_id,voyage_id,reason_code)
                select :id,rv.id,rv.voyage_id,case
                    when p.execution_mode <> 'VIRTUAL' and rv.status = 'RESERVED' then 'CHECK_IN_REQUIRED'
                    when p.execution_mode <> 'VIRTUAL' and rv.yard_state = 'TEMP_EXIT' then 'VEHICLE_OFF_SITE'
                    when p.execution_mode <> 'VIRTUAL' and rv.status = 'CHECKED_IN' and rv.actual_weight_kg is null then 'WEIGHT_REQUIRED'
                    else 'NOT_IN_PLAN' end
                from reservation_vehicles rv
                join reservations r on r.id = rv.reservation_id
                join placement_plans p on p.id = :id
                where rv.voyage_id = :voyage and r.boarding_stop_order <= :order and r.alighting_stop_order > :order
                    and r.status in ('CONFIRMED','PARTIALLY_CANCELLED') and rv.status in ('RESERVED','CHECKED_IN','LOADED')
                    and not exists(select 1 from vehicle_placements where placement_plan_id = :id and reservation_vehicle_id = rv.id)
                """).param("id", id).param("voyage", voyageId).param("order", stopOrder).update();
    }

    public int recordEngineUnplacedReason(long plan, long vehicle, String reason, JsonNode details) {
        return jdbc.sql("""
                update unplaced_vehicles set reason_code = :reason, details = cast(:details as jsonb)
                where placement_plan_id = :plan and reservation_vehicle_id = :vehicle and reason_code = 'NOT_IN_PLAN'
                """).param("plan", plan).param("vehicle", vehicle).param("reason", reason)
                .param("details", details.toString()).update();
    }

    public boolean hasStalePlacements(long id, int stopOrder, boolean operational) {
        return jdbc.sql("""
                select exists(select 1 from vehicle_placements vp
                    join reservation_vehicles rv on rv.id = vp.reservation_vehicle_id
                    join reservations r on r.id = rv.reservation_id join vessel_decks d on d.id = vp.vessel_deck_id
                    where vp.placement_plan_id = :id and (d.status <> 'ACTIVE'
                        or r.status not in ('CONFIRMED','PARTIALLY_CANCELLED') or r.alighting_stop_order <= :stop
                        or r.boarding_stop_order > :stop or rv.status not in ('RESERVED','CHECKED_IN','LOADED')
                        or (vp.length_mm,vp.width_mm,vp.height_mm,vp.weight_kg)
                            is distinct from (rv.length_mm,rv.width_mm,rv.height_mm,coalesce(rv.actual_weight_kg,rv.weight_kg))
                        or (:operational and rv.status <> 'LOADED'
                            and (rv.status <> 'CHECKED_IN' or rv.actual_weight_kg is null
                                or rv.yard_state = 'TEMP_EXIT' or r.boarding_stop_order <> :stop))))
                """).param("id", id).param("stop", stopOrder).param("operational", operational).query(Boolean.class).single();
    }

    public boolean hasMissingLoadedVehicles(long id, long voyageId, int stopOrder) {
        return jdbc.sql("""
                select exists(select 1 from reservation_vehicles rv join reservations r on r.id = rv.reservation_id
                left join vehicle_placements vp on vp.reservation_vehicle_id = rv.id and vp.placement_plan_id = :id
                where rv.voyage_id = :voyage and rv.status = 'LOADED' and r.alighting_stop_order <> :order
                    and (vp.id is null or not vp.is_fixed or rv.actual_position is null or not
                        (rv.actual_position @> jsonb_build_object('deckId',vp.vessel_deck_id,'xMm',vp.x_mm,
                            'yMm',vp.y_mm,'rotationDeg',vp.rotation_deg))))
                """).param("voyage", voyageId).param("id", id).param("order", stopOrder).query(Boolean.class).single();
    }

    public void saveValidation(long id, JsonNode validation) {
        jdbc.sql("update placement_plans set validation_result = cast(:result as jsonb) where id = :id")
                .param("result", validation.toString()).param("id", id).update();
    }

    public JsonNode findDetailRow(long id) {
        return jdbc.sql("select to_jsonb(p) from placement_plans p where id = :id")
                .param("id", id).query((row, index) -> json.readTree(row.getString(1))).single();
    }

    public Optional<Long> findApprovedId(long stop) {
        return jdbc.sql("select id from placement_plans where voyage_stop_id = :stop and status = 'APPROVED'")
                .param("stop", stop).query(Long.class).optional();
    }

    public List<JsonNode> findPlacements(long id) {
        return jdbc.sql("""
                select to_jsonb(v) from vehicle_placements v
                where placement_plan_id = :id
                order by loading_order, id
                """).param("id", id)
                .query((row, index) -> json.readTree(row.getString(1))).list();
    }

    public List<JsonNode> findUnplaced(long id) {
        return jdbc.sql("""
                select to_jsonb(v) from unplaced_vehicles v
                where placement_plan_id = :id
                order by reservation_vehicle_id
                """).param("id", id)
                .query((row, index) -> json.readTree(row.getString(1))).list();
    }

    public record PlanRow(long id, long stop, int revision, String status, String mode) {}
>>>>>>> 3842aa219ed8a72ca20441f974a7eb760382ed02
}
