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

    public BoardingCallService(JdbcTemplate db, AdminScopeService scope, VehicleOperationService operations,
            @Value("${rampway.boarding.loading-camera-ids:}") String cameras) {
        this.db = db;
        this.scope = scope;
        this.operations = operations;
        this.loadingCameras = new HashSet<>();
        for (String camera : cameras.split(",")) if (!camera.isBlank()) loadingCameras.add(camera.strip());
    }

    private void authorize(long actor, long stop) {
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor, stop, false);
    }

    // 승선 호출 화면의 조회 권한은 활성 선박 관리자 역할로 판단한다.
    @Transactional(readOnly = true)
    public List<Map<String, Object>> boardingStops(long actor) {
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
        if (scope.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        return db.queryForList("""
            select n->>'title' from members m cross join lateral jsonb_array_elements(m.notifications) n
            where m.id=? and n->>'type'='BOARDING_NO_SHOW' and n->>'readAt' is null
            order by n->>'createdAt' desc
            """, String.class, actor);
    }

    @Transactional
    public void start(long actor, long stop) {
        authorize(actor, stop);
        db.queryForList("select id from voyage_stops where id=? for update", stop);
        Integer active = db.queryForObject("select count(*) from boarding_calls where voyage_stop_id=? and status in ('CALLED','REMINDER_1','REMINDER_2','REMINDER_3')", Integer.class, stop);
        if (active != null && active > 0) return;
        var candidates = db.queryForList("""
            select rv.id, rv.plate_number, vp.loading_order, rv.status
            from vehicle_placements vp join placement_plans p on p.id=vp.placement_plan_id
            join reservation_vehicles rv on rv.id=vp.reservation_vehicle_id
            join reservations r on r.id=rv.reservation_id
            join voyage_stops s on s.id=p.voyage_stop_id
            where p.voyage_stop_id=? and p.status='APPROVED' and p.execution_mode='FINAL'
              and s.actual_arrival_at is not null and s.actual_departure_at is null
              and s.boarding_allowed and s.status='BOARDING' and r.boarding_stop_id=s.id
              and r.status in ('CONFIRMED','PARTIALLY_CANCELLED') and rv.status in ('RESERVED','CHECKED_IN')
              and vp.loading_order is not null
              and not exists (select 1 from boarding_calls c where c.voyage_stop_id=s.id and c.reservation_vehicle_id=rv.id)
            order by vp.loading_order, rv.id limit 1
            """, stop);
        if (candidates.isEmpty()) return;
        var row = candidates.get(0);
        if (!"CHECKED_IN".equals(row.get("status"))) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "BOARDING_NOT_READY", "다음 순번 차량의 현장 접수를 확인해 주세요.");
        }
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
                where id=? and status='ACTIVE' and deleted_at is null
                  and not exists (select 1 from jsonb_array_elements(notifications) n where n->>'id'=?)
                """, java.util.UUID.nameUUIDFromBytes(("boarding-call-" + id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(),
                row.get("plate_number") + " 차량이 3회 재호출 후에도 미입장했습니다.", Instant.now().toString(), stop, actor,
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
