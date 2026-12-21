package com.project.rampway.boarding;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import com.project.rampway.security.AdminRole;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BoardingCallService {
    private final JdbcTemplate db;
    private final AdminScopeService scope;
    private final VehicleOperationService operations;
    private final Set<String> loadingCameras;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final com.project.rampway.reservations.repository.ReservationVehicleRepository vehicles;

    public BoardingCallService(JdbcTemplate db, AdminScopeService scope, VehicleOperationService operations,
            org.springframework.context.ApplicationEventPublisher events,
            com.project.rampway.reservations.repository.ReservationVehicleRepository vehicles,
            @Value("${rampway.boarding.loading-camera-ids:}") String cameras) {
        this.db = db;
        this.scope = scope;
        this.operations = operations;
        this.events = events;
        this.vehicles = vehicles;
        this.loadingCameras = new HashSet<>();
        for (String camera : cameras.split(",")) if (!camera.isBlank()) loadingCameras.add(camera.strip());
    }

    public boolean schemaReady() {
        return Boolean.TRUE.equals(db.queryForObject("select to_regclass('public.boarding_calls') is not null", Boolean.class));
    }

    private void requireSchema() {
        if (!schemaReady()) throw new AdminRequestException(HttpStatus.SERVICE_UNAVAILABLE,
                "BOARDING_SCHEMA_REQUIRED", "승선 호출 DB 마이그레이션을 적용해 주세요.");
    }

    private void authorize(long actor, long stop) {
        requireSchema();
        var role = scope.role(actor);
        if (role != AdminRole.VESSEL_MANAGER && role != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, role == AdminRole.FIELD_MANAGER);
    }

    // 승선 호출 화면의 조회 권한은 활성 선박 관리자 역할로 판단한다.
    @Transactional(readOnly = true)
    public List<Map<String, Object>> boardingStops(long actor) {
        requireSchema();
        if (scope.role(actor) == AdminRole.FIELD_MANAGER) {
            return db.queryForList("""
                select s.id as "stopId", v.id as "voyageId", ship.name as "vesselName"
                from voyage_stops s join voyages v on v.id=s.voyage_id
                join vessels ship on ship.id=v.vessel_id
                join stop_assignments a on a.voyage_stop_id=s.id and a.member_id=? and a.ended_at is null
                where s.status='BOARDING' and s.boarding_allowed and s.actual_arrival_at is not null
                  and s.actual_departure_at is null order by ship.name,v.id,s.id
                """, actor);
        }
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        return db.queryForList("""
            select s.id as "stopId", v.id as "voyageId", ship.name as "vesselName"
            from voyage_stops s join voyages v on v.id=s.voyage_id
            join vessels ship on ship.id=v.vessel_id
            join vessel_assignments a on a.vessel_id=ship.id and a.member_id=? and a.ended_at is null
            where s.status='BOARDING' and s.boarding_allowed
              and s.actual_arrival_at is not null and s.actual_departure_at is null
            order by ship.name, v.id, s.id
            """, actor);
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> list(long actor, long stop) {
        authorize(actor, stop);
        return db.queryForList("select id, reservation_vehicle_id as \"vehicleId\", loading_order as \"loadingOrder\", plate_number as \"plateNumber\", status, next_at as \"nextAt\", updated_at as \"updatedAt\" from boarding_calls where voyage_stop_id=? order by loading_order", stop);
    }

    @Transactional(readOnly = true)
    public List<String> notifications(long actor) {
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER && scope.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        return db.queryForList("""
            select n->>'title' from members m cross join lateral jsonb_array_elements(m.notifications) n
            where m.id=? and n->>'type' in ('BOARDING_NO_SHOW','BOARDING_REPLAN_READY','BOARDING_REPLAN_FAILED') and n->>'readAt' is null
            order by n->>'createdAt' desc
            """, String.class, actor);
    }

    @Transactional
    public void start(long actor, long stop) {
        authorize(actor, stop);
        db.queryForList("select id from voyage_stops where id=? for update", stop);
        Integer active = db.queryForObject("select count(*) from boarding_calls where voyage_stop_id=? and status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3')", Integer.class, stop);
        if (active != null && active > 0) return;
        Integer unresolved = db.queryForObject("select count(*) from boarding_calls where voyage_stop_id=? and status='NO_SHOW_ALERTED'", Integer.class, stop);
        if (unresolved != null && unresolved > 0) return;
        Integer pendingReplan = db.queryForObject("""
            select count(*) from boarding_calls c join reservation_vehicles rv on rv.id=c.reservation_vehicle_id
            where c.voyage_stop_id=? and rv.status='NO_SHOW'
              and not exists (select 1 from placement_plans p where p.voyage_stop_id=c.voyage_stop_id
                and p.status='APPROVED' and p.execution_mode in ('FINAL','REARRANGEMENT')
                and p.approved_at >= c.updated_at)
            """, Integer.class, stop);
        if (pendingReplan != null && pendingReplan > 0)
            throw new AdminRequestException(HttpStatus.CONFLICT, "REPLAN_APPROVAL_REQUIRED", "노쇼 반영 재배치안을 검증하고 확정해 주세요.");

        var candidates = db.queryForList("""
            select rv.id, rv.plate_number, vp.loading_order, rv.status
            from vehicle_placements vp join placement_plans p on p.id=vp.placement_plan_id
            join reservation_vehicles rv on rv.id=vp.reservation_vehicle_id
            join reservations r on r.id=rv.reservation_id
            join voyage_stops s on s.id=p.voyage_stop_id
            where p.voyage_stop_id=? and p.status='APPROVED' and p.execution_mode in ('FINAL','REARRANGEMENT')
              and s.actual_arrival_at is not null and s.actual_departure_at is null
              and s.boarding_allowed and s.status='BOARDING' and r.boarding_stop_id=s.id
              and r.status in ('CONFIRMED','PARTIALLY_CANCELLED') and rv.status in ('RESERVED','CHECKED_IN')
              and vp.loading_order is not null
              and not exists (select 1 from boarding_calls c where c.voyage_stop_id=s.id and c.reservation_vehicle_id=rv.id)
            order by vp.loading_order, rv.id limit 1
            """, stop);
        if (candidates.isEmpty()) return;
        var row = candidates.get(0);
        db.update("""
            insert into boarding_calls(voyage_stop_id,reservation_vehicle_id,actor_id,loading_order,plate_number,status,next_at)
            values (?,?,?,?,?,'CALLED',now()+interval '60 seconds')
            """, stop, row.get("id"), actor, row.get("loading_order"), row.get("plate_number"));
    }

    @Transactional
    public void action(long actor, long stop, long id, boolean skip) {
        authorize(actor, stop);
        db.queryForList("select id from voyage_stops where id=? for update", stop);
        if (!skip) {
            Integer others = db.queryForObject("select count(*) from boarding_calls where voyage_stop_id=? and id<>? and status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3')", Integer.class, stop, id);
            if (others != null && others > 0) throw new AdminRequestException(HttpStatus.CONFLICT, "CALL_ACTIVE", "다른 차량이 호출 중입니다.");
        }
        int changed = db.update("""
            update boarding_calls set status=?, next_at=now()+interval '60 seconds',
              called_at=case when ? then called_at else now() end, updated_at=now()
            where id=? and voyage_stop_id=? and status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3','NO_SHOW_ALERTED')
            """, skip ? "SKIPPED" : "CALLED", skip, id, stop);
        if (changed == 0) throw new AdminRequestException(HttpStatus.CONFLICT, "CALL_CLOSED", "종료된 호출입니다.");
    }


    public record DecisionRecorded(long stop, long vesselActor, boolean noShow) {}

    // 현장 담당자가 해당 호출의 실제 탑승 여부를 확정한다.
    @Transactional
    public void fieldDecision(long actor, long stop, long id, boolean noShow) {
        requireSchema();
        if (scope.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, true);
        db.queryForList("select id from voyage_stops where id=? for update", stop);
        var rows = db.queryForList("select * from boarding_calls where id=? and voyage_stop_id=? for update", id, stop);
        if (rows.isEmpty()) throw new AdminRequestException(HttpStatus.NOT_FOUND, "CALL_NOT_FOUND", "호출을 찾을 수 없습니다.");
        var row = rows.get(0);
        String status = (String) row.get("status");
        if (!Set.of("CALLED","REMINDER_1","REMINDER_2","REMINDER_3","NO_SHOW_ALERTED").contains(status))
            throw new AdminRequestException(HttpStatus.CONFLICT, "CALL_CLOSED", "이미 종료된 호출입니다.");
        long vehicle = ((Number) row.get("reservation_vehicle_id")).longValue();
        long vesselActor = ((Number) row.get("actor_id")).longValue();
        if (noShow) {
            if (!"NO_SHOW_ALERTED".equals(status))
                throw new AdminRequestException(HttpStatus.CONFLICT, "CALL_NOT_ALERTED", "재호출 안내가 끝난 후 노쇼를 확정해 주세요.");
            var target = vehicles.findByIdForUpdate(vehicle).orElseThrow();
            if (!Set.of("RESERVED","CHECKED_IN").contains(target.getStatus()))
                throw new AdminRequestException(HttpStatus.CONFLICT, "VEHICLE_STATE_CHANGED", "이미 차량 상태가 변경되었습니다.");
            target.setStatus("NO_SHOW");
            db.update("update boarding_calls set status='SKIPPED',updated_at=now() where id=?", id);
        } else {
            operations.complete(VehicleOperation.LOAD, actor, vehicle, stop, "boarding-call-" + id);
            db.update("update boarding_calls set status='BOARDED',updated_at=now() where id=?", id);
        }
        String notificationId = java.util.UUID.nameUUIDFromBytes(("boarding-call-" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        db.update("""
            update members m set notifications=(
              select jsonb_agg(case when n->>'id'=? then jsonb_set(n,'{readAt}',to_jsonb(cast(? as text))) else n end order by ord)
              from jsonb_array_elements(m.notifications) with ordinality as x(n,ord))
            where exists (select 1 from jsonb_array_elements(m.notifications) n where n->>'id'=?)
            """, notificationId, Instant.now().toString(), notificationId);
        events.publishEvent(new DecisionRecorded(stop, vesselActor, noShow));
    }
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void notifyReplan(long stop, long actor, boolean success) {
        String type = success ? "BOARDING_REPLAN_READY" : "BOARDING_REPLAN_FAILED";
        String title = success ? "노쇼 반영 재배치 초안이 생성되었습니다. 검증 후 확정해 주세요."
                : "노쇼 반영 재배치 추천에 실패했습니다. 배치 관리에서 다시 실행해 주세요.";
        String id = java.util.UUID.nameUUIDFromBytes((type + "-" + stop + "-" + Instant.now()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        db.update("""
            update members set notifications=notifications || jsonb_build_array(jsonb_build_object(
              'id',cast(? as text),'type',cast(? as text),'title',cast(? as text),
              'createdAt',cast(? as text),'readAt',null,'targetType','VOYAGE_STOP','targetId',cast(? as text)))
            where (id=? or id in (select member_id from stop_assignments where voyage_stop_id=? and ended_at is null))
              and status='ACTIVE' and deleted_at is null
            """, id, type, title, Instant.now().toString(), stop, actor, stop);
    }

    public List<Map<String, Object>> resumableStops() {
        return db.queryForList("""
            select distinct c.voyage_stop_id as stop, c.actor_id as actor
            from boarding_calls c join reservation_vehicles rv on rv.id=c.reservation_vehicle_id
            where c.status='SKIPPED' and rv.status='NO_SHOW'
              and exists (select 1 from placement_plans p where p.voyage_stop_id=c.voyage_stop_id
                and p.status='APPROVED' and p.execution_mode in ('FINAL','REARRANGEMENT') and p.approved_at >= c.updated_at)
              and not exists (select 1 from boarding_calls later where later.voyage_stop_id=c.voyage_stop_id
                and later.updated_at > c.updated_at)
            """);
    }

    public List<Long> activeIds() {
        return db.queryForList("select id from boarding_calls where status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3') order by id", Long.class);
    }

    @Transactional
    public boolean advance(long id) {
        var stops = db.queryForList("select s.id from voyage_stops s join boarding_calls c on c.voyage_stop_id=s.id where c.id=? for update of s skip locked", Long.class, id);
        if (stops.isEmpty()) return false;
        var rows = db.queryForList("""
            select * from boarding_calls where id=? and status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3')
            for update skip locked
            """, id);
        if (rows.isEmpty()) return false;
        var row = rows.get(0);
        long stop = ((Number) row.get("voyage_stop_id")).longValue();
        long vehicle = ((Number) row.get("reservation_vehicle_id")).longValue();
        long actor = ((Number) row.get("actor_id")).longValue();
        authorize(actor, stop);
        if (!loadingCameras.isEmpty()) {
            // AI 예비 매칭만 신뢰하지 않고 담당 카메라와 호출 시각을 함께 확인한다.
            var logs = db.queryForList("""
                select id, reservation_vehicle_id, camera_id from plate_logs where (reservation_vehicle_id=? or reservation_vehicle_id is null) and voyage_stop_id=?
                  and recognition_type='LOADING' and status='SUCCESS' and recognized_at >= ?
                  and replace(upper(coalesce(corrected_plate_number,plate_number)),' ','') = replace(upper(?),' ','')
                order by recognized_at desc limit 20
                """, vehicle, stop, row.get("called_at"), row.get("plate_number"));
            var matched = logs.stream().filter(log -> loadingCameras.contains(log.get("camera_id"))).findFirst();
            if (matched.isPresent()) {
                if (matched.get().get("reservation_vehicle_id") == null) {
                    // 동일 기항지의 유효 예약에서 번호판이 유일할 때만 자동 매칭한다.
                    Integer count = db.queryForObject("""
                        select count(*) from reservation_vehicles rv join reservations r on r.id=rv.reservation_id
                        where r.boarding_stop_id=? and r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                          and rv.status in ('RESERVED','CHECKED_IN','LOADED') and rv.plate_number=?
                        """, Integer.class, stop, row.get("plate_number"));
                    if (count == null || count != 1) return false;
                    db.update("update plate_logs set reservation_vehicle_id=?, matched_at=now(), matched_by=? where id=? and reservation_vehicle_id is null",
                            vehicle, actor, matched.get().get("id"));
                }
                operations.complete(VehicleOperation.LOAD, actor, vehicle, stop, "boarding-call-" + id);
                db.update("update boarding_calls set status=?,updated_at=now() where id=?",
                        BoardingCallPhase.valueOf((String) row.get("status")).onRecognition().name(), id);
                return true;
            }
        }
        Boolean due = db.queryForObject("select next_at <= now() from boarding_calls where id=?", Boolean.class, id);
        if (!Boolean.TRUE.equals(due)) return false;
        String next = BoardingCallPhase.valueOf((String) row.get("status")).onTimeout().name();
        db.update("update boarding_calls set status=?,next_at=now()+interval '60 seconds',updated_at=now() where id=?", next, id);
        if ("NO_SHOW_ALERTED".equals(next)) {
            db.update("""
                update members set notifications=notifications || jsonb_build_array(jsonb_build_object(
                  'id',cast(? as text),'type','BOARDING_NO_SHOW','title',cast(? as text),
                  'createdAt',cast(? as text),'readAt',null,'targetType','VOYAGE_STOP','targetId',cast(? as text)))
                where (id=? or id in (select member_id from stop_assignments where voyage_stop_id=cast(? as bigint) and ended_at is null))
                  and status='ACTIVE' and deleted_at is null
                  and not exists (select 1 from jsonb_array_elements(notifications) n where n->>'id'=?)
                """, java.util.UUID.nameUUIDFromBytes(("boarding-call-" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(),
                row.get("plate_number") + " 차량이 3회 재호출 후에도 미입장했습니다.", Instant.now().toString(), stop, actor, stop,
                java.util.UUID.nameUUIDFromBytes(("boarding-call-" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
        }
        return false;
    }

    @Transactional
    public void continueAfter(long id) {
        var row = db.queryForMap("select actor_id,voyage_stop_id from boarding_calls where id=?", id);
        start(((Number) row.get("actor_id")).longValue(), ((Number) row.get("voyage_stop_id")).longValue());
    }
}
