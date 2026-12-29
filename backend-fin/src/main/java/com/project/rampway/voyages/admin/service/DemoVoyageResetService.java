package com.project.rampway.voyages.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.voyages.repository.VoyageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

// 명시적으로 허용한 시연 항차의 운항 처리와 배치만 한 트랜잭션으로 초기화한다.
@Service
public class DemoVoyageResetService {
    private static final Logger log = LoggerFactory.getLogger(DemoVoyageResetService.class);
    private final VoyageRepository voyages;
    private final AdminScopeService scopes;
    private final JdbcTemplate db;
    private final Set<String> allowed;

    public DemoVoyageResetService(VoyageRepository voyages, AdminScopeService scopes, JdbcTemplate db,
                                 @Value("${rampway.demo.reset-voyages:}") String numbers) {
        this.voyages = voyages;
        this.scopes = scopes;
        this.db = db;
        this.allowed = Arrays.stream(numbers.split(",")).map(String::trim)
                .filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    @Transactional(readOnly = true)
    public boolean available(long actor, long id) {
        var voyage = voyages.findById(id).orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "항차를 찾을 수 없습니다."));
        scopes.requireVessel(actor, voyage.getVesselId(), false);
        return allowed.contains(voyage.getVoyageNumber()) && !"CANCELLED".equals(voyage.getStatus());
    }

    @Transactional
    public void reset(long actor, long id, String confirmation) {
        var voyage = voyages.findByIdForUpdate(id)
                .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "항차를 찾을 수 없습니다."));
        scopes.requireVessel(actor, voyage.getVesselId(), false);
        if (!allowed.contains(voyage.getVoyageNumber()) || !"RESET_DEMO".equals(confirmation)) {
            throw problem(HttpStatus.FORBIDDEN, "시연 초기화가 허용되지 않은 항차입니다.");
        }
        if ("CANCELLED".equals(voyage.getStatus())) {
            throw problem(HttpStatus.CONFLICT, "취소된 항차는 초기화할 수 없습니다.");
        }
        validateDemoData(id);
        db.update("delete from public.vehicle_events where voyage_id=? and event_type not in ('CHECK_IN','WEIGH','SCALE_ASSIGN','SCALE_RELEASE')", id);
        db.update("delete from public.passenger_events where voyage_id=?", id);
        db.update("""
                update public.vehicle_events e set plate_log_id=null from public.plate_logs l
                where e.plate_log_id=l.id and l.voyage_id=? and l.recognition_type<>'ENTRY'
                """, id);
        db.update("delete from public.plate_logs where voyage_id=? and recognition_type<>'ENTRY'", id);
        db.update("delete from public.unplaced_vehicles where voyage_id=?", id);
        db.update("delete from public.vehicle_placements where voyage_id=?", id);
        db.update("update public.placement_jobs set previous_plan_id=null where voyage_id=?", id);
        db.update("update public.placement_plans set previous_plan_id=null where voyage_id=?", id);
        db.update("delete from public.placement_plans where voyage_id=?", id);
        db.update("delete from public.placement_jobs where voyage_id=?", id);
        db.update("""
                update public.reservation_vehicles set
                  status=case when checked_in_at is null then 'RESERVED' else 'CHECKED_IN' end,
                  loaded_at=null, unloaded_at=null, actual_position=null, yard_space_code=null,
                  yard_state=case when checked_in_at is null then null else 'WAITING' end, updated_at=now()
                where voyage_id=? and status in ('RESERVED','CHECKED_IN','LOADED','UNLOADED','NO_SHOW')
                """, id);
        db.update("""
                update public.passengers p set status='RESERVED',boarded_at=null,alighted_at=null,updated_at=now()
                from public.reservations r where p.reservation_id=r.id and r.voyage_id=?
                  and p.status in ('BOARDED','ALIGHTED','NO_SHOW')
                """, id);
        // 보호 공간 해제 이력은 기존 행에서 되돌릴 수 없어 시연 구간을 다시 만든다.
        db.update("delete from public.voyage_segments where voyage_id=?", id);
        db.update("""
                insert into public.voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status)
                select ?, s.id, n.id, s.stop_order, 'OPEN'
                from public.voyage_stops s join public.voyage_stops n
                  on n.voyage_id=s.voyage_id and n.stop_order=s.stop_order+1
                where s.voyage_id=?
                """, id, id);
        db.update("""
                update public.voyage_stops set status='SCHEDULED',actual_arrival_at=null,actual_departure_at=null,
                  ramp_state='CLOSED',ramp_closed_at=null,ramp_closed_by=null,updated_at=now() where voyage_id=?
                """, id);
        db.update("""
                update public.voyages set status='SCHEDULED',status_reason=null,actual_departure_at=null,
                  actual_arrival_at=null,updated_at=now() where id=?
                """, id);
        log.info("Demo voyage reset: voyageId={}, actorId={}", id, actor);
    }

    private void validateDemoData(long id) {
        db.execute("set local lock_timeout = '8s'");
        // 같은 항차에서 진행 중인 작업이나 실제 예약을 발견하면 전체 변경을 중단한다.
        if (exists("select exists(select 1 from public.placement_jobs where voyage_id=? and status in ('QUEUED','RUNNING'))", id)) {
            throw problem(HttpStatus.CONFLICT, "배치 생성 작업이 진행 중입니다. 완료 후 초기화해 주세요.");
        }
        if (exists("""
                select exists(select 1 from public.reservations r where r.voyage_id=? and
                  (r.status <> 'CONFIRMED' or not (
                    r.reservation_number ~ '^ESTR-20270101-1600-V(0[1-9]|1[0-9]|2[0-6])$'
                    or r.reservation_number ~ '^RW-JW-SB-20270101-D16-V0[1-6]$'
                    or r.reservation_number ~ '^RW-STOW-S3-V(0[1-9]|1[0-9]|2[0-6])$'
                    or r.reservation_number ~ '^RW-JW-SB-20270101-V0[1-6]$')))
                """, id)
                || exists("""
                select exists(select 1 from public.payments p join public.reservations r on r.id=p.reservation_id
                  where r.voyage_id=? and p.provider is distinct from 'DEMO_ONSITE')
                """, id)) {
            throw problem(HttpStatus.CONFLICT, "시연 예약 외의 예약 또는 실제 결제가 있어 초기화를 중단했습니다.");
        }
    }

    private void requireHistoryScope(long actor, long id, long stop, String kind, boolean lock) {
        var voyage = (lock ? voyages.findByIdForUpdate(id) : voyages.findById(id))
                .orElseThrow(() -> problem(HttpStatus.NOT_FOUND, "항차를 찾을 수 없습니다."));
        if (!allowed.contains(voyage.getVoyageNumber()) || "CANCELLED".equals(voyage.getStatus()))
            throw problem(HttpStatus.FORBIDDEN, "시연 초기화가 허용되지 않은 항차입니다.");
        if (kind == null || !Set.of("ENTRY", "LOADING", "UNLOADING", "BOARDING", "ALIGHTING", "PLACEMENT").contains(kind))
            throw problem(HttpStatus.BAD_REQUEST, "초기화 종류를 확인해 주세요.");
        if (!exists("select exists(select 1 from public.voyage_stops where voyage_id=? and id=" + stop + ")", id))
            throw problem(HttpStatus.BAD_REQUEST, "항차에 속한 기항지를 선택해 주세요.");
        if ("ENTRY".equals(kind) || "BOARDING".equals(kind)) scopes.requireStop(actor, stop, false);
        else scopes.requireVessel(actor, voyage.getVesselId(), false);
    }

    @Transactional(readOnly = true)
    public boolean historyAvailable(long actor, long id, long stop, String kind) {
        requireHistoryScope(actor, id, stop, kind, false);
        return true;
    }

    // 선택 기항지의 기록을 초기화한다. 배치 연결 초기화는 항차 전체에 적용한다.
    @Transactional
    public void resetHistory(long actor, long id, long stop, String kind, String confirmation) {
        if (!"RESET_DEMO_HISTORY".equals(confirmation))
            throw problem(HttpStatus.FORBIDDEN, "초기화 확인이 필요합니다.");
        requireHistoryScope(actor, id, stop, kind, true);
        validateDemoData(id);
        // 운영 기록과 동시에 변경되지 않도록 해당 항차의 차량·여객을 잠근다.
        db.queryForList("select id from public.reservation_vehicles where voyage_id=? order by id for update", Long.class, id);
        db.queryForList("""
                select p.id from public.passengers p join public.reservations r on r.id=p.reservation_id
                where r.voyage_id=? order by p.id for update of p
                """, Long.class, id);
        switch (kind) {
            case "ENTRY", "LOADING", "UNLOADING" -> {
                db.update("""
                        update public.vehicle_events e set plate_log_id=null from public.plate_logs l
                        where e.plate_log_id=l.id and l.voyage_id=? and l.voyage_stop_id=? and l.recognition_type=?
                        """, id, stop, kind);
                db.update("delete from public.plate_logs where voyage_id=? and voyage_stop_id=? and recognition_type=?",
                        id, stop, kind);
            }
            case "ALIGHTING" -> {
                if (existsAtStop("""
                        select exists(select 1 from public.vehicle_events later
                        where later.voyage_id=? and later.event_type in ('LOAD','POSITION') and
                          later.occurred_at > (select min(u.occurred_at) from public.vehicle_events u
                            where u.voyage_id=later.voyage_id and u.voyage_stop_id=? and u.event_type='UNLOAD'))
                        """, id, stop))
                    throw problem(HttpStatus.CONFLICT, "하선 이후 차량 이동 기록이 있습니다. 전체 시연 초기화를 이용해 주세요.");
                if (existsAtStop("""
                        select exists(select 1 from public.vehicle_events where voyage_id=? and voyage_stop_id=?
                          and event_type='UNLOAD')
                        """, id, stop)) {
                    if (existsAtStop("""
                            select exists(select 1 from public.vehicle_events e
                            join public.reservation_vehicles v on v.id=e.reservation_vehicle_id
                            where e.voyage_id=? and e.voyage_stop_id=? and e.event_type='UNLOAD'
                            and (v.status<>'UNLOADED' or not exists (
                              select 1 from public.vehicle_events l where l.reservation_vehicle_id=v.id
                              and l.event_type='LOAD')))
                            """, id, stop)) throw problem(HttpStatus.CONFLICT, "승선 원본 기록을 확인해 주세요.");
                    db.update("""
                            update public.reservation_vehicles v set status='LOADED',unloaded_at=null,
                              actual_position=coalesce(
                                (select e.details->'position' from public.vehicle_events e
                                 where e.reservation_vehicle_id=v.id and e.event_type='POSITION'
                                 order by e.occurred_at desc,e.id desc limit 1),
                                (select jsonb_build_object('deckId',p.vessel_deck_id,'xMm',p.x_mm,
                                  'yMm',p.y_mm,'rotationDeg',p.rotation_deg)
                                 from public.vehicle_events e join public.vehicle_placements p
                                   on p.placement_plan_id=e.placement_plan_id
                                   and p.reservation_vehicle_id=e.reservation_vehicle_id
                                 where e.reservation_vehicle_id=v.id and e.event_type='LOAD'
                                 order by e.occurred_at desc,e.id desc limit 1)),updated_at=now()
                            where v.voyage_id=? and exists(select 1 from public.vehicle_events e
                              where e.reservation_vehicle_id=v.id and e.voyage_stop_id=? and e.event_type='UNLOAD')
                            """, id, stop);
                    if (exists("select exists(select 1 from public.reservation_vehicles where voyage_id=? and status='LOADED' and actual_position is null)", id))
                        throw problem(HttpStatus.CONFLICT, "복원할 차량 배치 좌표가 없습니다. 전체 시연 초기화를 이용해 주세요.");
                    db.update("delete from public.vehicle_events where voyage_id=? and voyage_stop_id=? and event_type='UNLOAD'", id, stop);
                }
                db.update("""
                        update public.passengers p set status='BOARDED',alighted_at=null,updated_at=now()
                        where p.id in (select passenger_id from public.passenger_events
                          where voyage_id=? and voyage_stop_id=? and event_type='ALIGHT') and p.status='ALIGHTED'
                        """, id, stop);
                db.update("delete from public.passenger_events where voyage_id=? and voyage_stop_id=? and event_type='ALIGHT'", id, stop);
            }
            case "BOARDING" -> {
                if (existsAtStop("""
                        select exists(select 1 from public.vehicle_events l join public.vehicle_events u
                          on u.reservation_vehicle_id=l.reservation_vehicle_id and u.event_type='UNLOAD'
                          where l.voyage_id=? and l.voyage_stop_id=? and l.event_type='LOAD')
                        """, id, stop) || existsAtStop("""
                        select exists(select 1 from public.passenger_events b join public.passenger_events a
                          on a.passenger_id=b.passenger_id and a.event_type='ALIGHT'
                          where b.voyage_id=? and b.voyage_stop_id=? and b.event_type='BOARD')
                        """, id, stop))
                    throw problem(HttpStatus.CONFLICT, "해당 차량·여객의 하선 이력을 먼저 초기화해 주세요.");
                if (existsAtStop("""
                        select exists(select 1 from public.vehicle_events l join public.vehicle_events p
                          on p.reservation_vehicle_id=l.reservation_vehicle_id and p.event_type='POSITION'
                          where l.voyage_id=? and l.voyage_stop_id=? and l.event_type='LOAD'
                            and p.voyage_stop_id<>l.voyage_stop_id)
                        """, id, stop))
                    throw problem(HttpStatus.CONFLICT, "다른 기항지의 차량 위치 기록이 있습니다. 전체 시연 초기화를 이용해 주세요.");
                db.update("""
                        with target as (
                          select distinct reservation_vehicle_id from public.vehicle_events
                          where voyage_id=? and voyage_stop_id=? and event_type='LOAD'
                        ), removed as (
                          delete from public.vehicle_events e using target t
                          where e.reservation_vehicle_id=t.reservation_vehicle_id and e.voyage_id=?
                            and (e.event_type='POSITION' or (e.event_type='LOAD' and e.voyage_stop_id=?))
                          returning e.reservation_vehicle_id
                        )
                        update public.reservation_vehicles v set status='CHECKED_IN',loaded_at=null,unloaded_at=null,
                          actual_position=null,yard_state='WAITING',yard_space_code=null,updated_at=now()
                        where v.id in (select reservation_vehicle_id from removed) and v.status='LOADED'
                        """, id, stop, id, stop);
                db.update("""
                        update public.passengers p set status='RESERVED',boarded_at=null,alighted_at=null,updated_at=now()
                        where p.id in (select passenger_id from public.passenger_events
                          where voyage_id=? and voyage_stop_id=? and event_type='BOARD') and p.status='BOARDED'
                        """, id, stop);
                db.update("delete from public.passenger_events where voyage_id=? and voyage_stop_id=? and event_type='BOARD'", id, stop);
            }
            case "PLACEMENT" -> {
                if (exists("""
                        select exists(select 1 from public.vehicle_events where voyage_id=?
                          and event_type in ('LOAD','UNLOAD','POSITION','TTS_CALL'))
                        """, id)) throw problem(HttpStatus.CONFLICT, "승하선 이력을 먼저 초기화해 주세요.");
                db.update("delete from public.unplaced_vehicles where voyage_id=?", id);
                db.update("delete from public.vehicle_placements where voyage_id=?", id);
                db.update("update public.placement_jobs set previous_plan_id=null where voyage_id=?", id);
                db.update("update public.placement_plans set previous_plan_id=null where voyage_id=?", id);
                db.update("delete from public.placement_plans where voyage_id=?", id);
                db.update("delete from public.placement_jobs where voyage_id=?", id);
            }
            default -> throw problem(HttpStatus.BAD_REQUEST, "초기화 종류를 확인해 주세요.");
        }
        log.info("Demo history reset: voyageId={}, stopId={}, kind={}, actorId={}", id, stop, kind, actor);
    }

    private boolean existsAtStop(String sql, long id, long stop) {
        return Boolean.TRUE.equals(db.queryForObject(sql, Boolean.class, id, stop));
    }
    private boolean exists(String sql, long id) {
        return Boolean.TRUE.equals(db.queryForObject(sql, Boolean.class, id));
    }

    private AdminRequestException problem(HttpStatus status, String message) {
        return new AdminRequestException(status, "DEMO_RESET_UNAVAILABLE", message);
    }
}
