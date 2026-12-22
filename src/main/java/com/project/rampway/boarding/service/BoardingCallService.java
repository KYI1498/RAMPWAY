package com.project.rampway.boarding.service;

import static java.time.temporal.ChronoUnit.MICROS;
import com.project.rampway.boarding.dto.BoardingCallDto.*;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.members.repository.StopAssignmentRepository;
import com.project.rampway.placement.repository.*;
import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.plates.entity.PlateLog;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.reservations.admin.service.VehicleOperation;
import com.project.rampway.reservations.admin.service.VehicleOperationService;
import com.project.rampway.reservations.entity.VehicleEvent;
import com.project.rampway.reservations.admin.dto.VehicleCompletion;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.time.Instant;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 호출·재생·재배치 상태는 기존 VehicleEvent.details에 함께 보관한다.
@Service
@Transactional(readOnly=true)
public class BoardingCallService {
    private static final Set<String> SPEAKING=Set.of("CALLED","REMINDER_1","REMINDER_2","REMINDER_3");
    private static final Set<String> OPEN=Set.of("CALLED","REMINDER_1","REMINDER_2","REMINDER_3","NO_SHOW_ALERTED","ENTERED");
    private final VehicleEventRepository records;
    private final AdminScopeService scope;
    private final VehicleOperationService operations;
    private final ApplicationEventPublisher publisher;
    private final ReservationVehicleRepository vehicles;
    private final ReservationRepository reservations;
    private final VoyageStopRepository stops;
    private final VoyageRepository voyages;
    private final VesselRepository vessels;
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final PlacementJobRepository jobs;
    private final PlateLogRepository plates;
    private final MemberRepository members;
    private final StopAssignmentRepository assignments;
    private final Set<String> loadingCameras=new HashSet<>();

    public BoardingCallService(VehicleEventRepository records,AdminScopeService scope,VehicleOperationService operations,
            ApplicationEventPublisher publisher,ReservationVehicleRepository vehicles,ReservationRepository reservations,
            VoyageStopRepository stops,VoyageRepository voyages,VesselRepository vessels,PlacementPlanRepository plans,
            VehiclePlacementRepository placements,PlacementJobRepository jobs,PlateLogRepository plates,
            MemberRepository members,StopAssignmentRepository assignments,
            @Value("${rampway.boarding.loading-camera-ids:}") String cameras) {
        this.records=records; this.scope=scope; this.operations=operations; this.publisher=publisher;
        this.vehicles=vehicles; this.reservations=reservations; this.stops=stops; this.voyages=voyages;
        this.vessels=vessels; this.plans=plans; this.placements=placements; this.jobs=jobs;
        this.plates=plates; this.members=members; this.assignments=assignments;
        for(String camera:cameras.split(",")) if(!camera.isBlank()) loadingCameras.add(camera.strip());
    }
    // DB 시각 정밀도와 맞춰 호출·재생 단계 비교에서 나노초 차이로 오인하지 않도록 한다.
    private static Instant now() { return Instant.now().truncatedTo(MICROS); }
    private static ObjectNode object() { return JsonNodeFactory.instance.objectNode(); }
    private static Instant instant(JsonNode node) { return Instant.parse(node.asText()); }
    // 공백·하이픈·영문 대소문자 차이를 제거해 번호판을 비교한다.
    private static String normalized(String plate) { return plate==null ? "" : plate.replaceAll("[\\s-]","").toUpperCase(Locale.ROOT); }
    private static AdminRequestException conflict(String code,String message) { return new AdminRequestException(HttpStatus.CONFLICT,code,message); }
    private static JsonNode state(VehicleEvent call) { return call.getDetails().path("boarding"); }
    private static long callId(VehicleEvent call) { return state(call).path("id").asLong(); }
    private static String status(VehicleEvent call) { return state(call).path("status").asText(); }
    // 기존 details의 다른 정보를 보존하고 복사본을 할당해 JPA가 JSON 변경을 감지하도록 한다.
    private static void section(VehicleEvent call,String key,JsonNode value) {
        ObjectNode details=call.getDetails().deepCopy(); details.set(key,value); call.setDetails(details);
    }
    // 호출 단계와 다음 확인 시각을 갱신한다. 재호출 시작 시에만 호출 시각을 새로 기록한다.
    private static void transition(VehicleEvent call,String phase,Instant at,boolean reset) {
        ObjectNode data=state(call).deepCopy();
        data.put("status",phase).put("updated_at",at.toString()).put("next_at",at.plusSeconds(60).toString());
        if(reset) data.put("called_at",at.toString());
        section(call,"boarding",data);
    }
    // 현재 DB 권한과 담당 배정을 확인한다. 토큰에 적힌 과거 권한만으로 허용하지 않는다.
    private void authorize(long actor,long stop) {
        var role=scope.role(actor);
        if(role!=AdminRole.VESSEL_MANAGER && role!=AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        scope.requireStop(actor,stop,role==AdminRole.FIELD_MANAGER);
    }
    // 램프 제어·인식 확인·주차 완료는 담당 선박 관리자에게만 허용한다.
    private void vesselActor(long actor,long stop) {
        authorize(actor,stop); if(scope.role(actor)!=AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
    }
    // 기항지 행을 잠가 여러 화면과 스케줄러가 같은 차량을 동시에 진행시키지 못하게 한다.
    private VoyageStop lock(long stop) { return stops.findByIdForUpdate(stop).orElseThrow(AdminScopeService::forbidden); }
    // 기항지의 운항편을 통해 실제 선박을 찾고 장비 상태를 바꿀 때는 선박도 잠근다.
    private Vessel ship(VoyageStop stop,boolean lock) {
        long vessel=voyages.findById(stop.getVoyageId()).orElseThrow().getVesselId();
        return (lock ? vessels.findByIdForUpdate(vessel) : vessels.findById(vessel)).orElseThrow();
    }
    // 다른 기항지의 개방 기록을 재사용하지 않고 현재 기항지의 개방 완료 여부를 검사한다.
    private void requireRamp(VoyageStop stop) {
        var ramp=ship(stop,false).getEquipmentConfig().path("boardingRamp");
        if(!"OPEN".equals(ramp.path("state").asText()) || !String.valueOf(stop.getId()).equals(ramp.path("stopId").asText()))
            throw conflict("RAMP_CLOSED","현재 기항지의 램프 개방을 확인해 주세요.");
    }
    // 기존 TTS 이벤트 중 승선 호출 메타데이터가 있는 기록만 선적 순서로 반환한다.
    private List<VehicleEvent> calls(long stop) {
        return records.findByEventTypeAndVoyageStopId("TTS_CALL",stop).stream().filter(e->state(e).isObject())
                .sorted(Comparator.comparingInt(e->state(e).path("loading_order").asInt())).toList();
    }
    // 이관 전 호출 ID를 유지하면서 해당 기항지에 속한 호출만 찾는다.
    private VehicleEvent call(long stop,long id) {
        return records.findBoardingCall(id).filter(e->e.getVoyageStopId()==stop)
                .orElseThrow(()->new AdminRequestException(HttpStatus.NOT_FOUND,"CALL_NOT_FOUND","호출을 찾을 수 없습니다."));
    }
    // DB 저장 형식과 화면 응답을 분리하고 기존 API의 필드명을 유지한다.
    private Call view(VehicleEvent call) {
        var data=state(call);
        return new Call(callId(call),call.getReservationVehicleId(),data.path("loading_order").asInt(),data.path("plate_number").asText(),
                status(call),instant(data.path("called_at")),instant(data.path("next_at")),instant(data.path("updated_at")));
    }
    // 로그인 관리자의 실제 배정 범위에서 현재 승선 중인 기항지만 조회한다.
    public List<Stop> boardingStops(long actor) {
        var role=scope.role(actor);
        if(role!=AdminRole.FIELD_MANAGER && role!=AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        var allowed=scope.read(actor,role); List<VoyageStop> candidates;
        if(role==AdminRole.FIELD_MANAGER) candidates=stops.findAllById(allowed.voyageStopIds());
        else {
            var ids=allowed.vesselIds().stream().flatMap(id->voyages.findByVesselId(id).stream()).map(v->v.getId()).toList();
            candidates=ids.isEmpty() ? List.of() : stops.findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(ids);
        }
        return candidates.stream().filter(s->"BOARDING".equals(s.getStatus()) && Boolean.TRUE.equals(s.getBoardingAllowed())
                && s.getActualArrivalAt()!=null && s.getActualDepartureAt()==null)
                .map(s->new Stop(s.getId(),s.getVoyageId(),ship(s,false).getName()))
                .sorted(Comparator.comparing(Stop::vesselName).thenComparingLong(Stop::voyageId).thenComparingLong(Stop::stopId)).toList();
    }
    public List<Call> list(long actor,long stop) { authorize(actor,stop); return calls(stop).stream().map(this::view).toList(); }
    // 목록 API의 기본 배열 응답은 그대로 두고 화면이 명시적으로 요청할 때 준비 상태를 제공한다.
    public Status status(long actor,long stopId) {
        authorize(actor,stopId); var stop=stops.findById(stopId).orElseThrow();
        var equipment=ship(stop,false).getEquipmentConfig();
        var entry=equipment.path("boardingEntry"); var ramp=equipment.path("boardingRamp");
        boolean closed="CLOSED".equals(entry.path("state").asText()) && String.valueOf(stopId).equals(entry.path("stopId").asText());
        String rampState=String.valueOf(stopId).equals(ramp.path("stopId").asText()) ? ramp.path("state").asText("CLOSED") : "CLOSED";
        var rows=calls(stopId); var active=rows.stream().filter(c->OPEN.contains(status(c))).findFirst().orElse(null);
        var plan=approved(stopId).stream().max(Comparator.comparingLong(PlacementPlan::getId)).orElse(null);
        var replan=rows.stream().filter(this::pending).findFirst().orElse(null);
        Long jobId=replan!=null && replan.getDetails().path("boardingReplan").path("job_id").isNumber()
                ? replan.getDetails().path("boardingReplan").path("job_id").asLong() : null;
        String replanState=replan==null ? "NONE" : jobId==null
                ? (replan.getDetails().path("boardingReplan").hasNonNull("error_code") ? "FAILED" : "PENDING")
                : (approvedReplan(replan) ? "APPROVED" : "APPROVAL_REQUIRED");
        String ready=stop.getActualArrivalAt()==null || stop.getActualDepartureAt()!=null ? "VESSEL_NOT_AT_STOP"
                : "ARRIVED".equals(stop.getStatus()) ? "UNLOADING"
                : !closed ? "ENTRY_OPEN" : plan==null ? "PLAN_REQUIRED" : !"OPEN".equals(rampState) ? "RAMP_CLOSED"
                : replan!=null ? "REPLAN_"+replanState : active!=null ? status(active)
                : rows.stream().anyMatch(c->"SKIPPED".equals(status(c)) && "CHECKED_IN".equals(vehicles.findById(c.getReservationVehicleId()).orElseThrow().getStatus()))
                ? "DEFERRED_VEHICLES_REMAIN" : "READY";
        return new Status(stopId,closed,rampState,ready,active==null ? null : callId(active),plan==null ? null : plan.getId(),jobId,replanState,rows.stream().map(this::view).toList());
    }

    // 기존 회원 알림 저장소에서 미확인 승선 지연·재계산 결과 알림을 읽는다.
    public List<String> notifications(long actor) {
        var role=scope.role(actor);
        if(role!=AdminRole.FIELD_MANAGER && role!=AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
        return members.findBoardingNotifications(actor);
    }
    // 가상 배치를 제외한 실제 배치 승인 결과만 승선 순서의 기준으로 사용한다.
    private List<PlacementPlan> approved(long stop) {
        return plans.findByVoyageStopId(stop).stream().filter(p->"APPROVED".equals(p.getStatus()) && Set.of("FINAL","REARRANGEMENT").contains(p.getExecutionMode())).toList();
    }
    // 노쇼 후 아직 호출 재개가 끝나지 않은 재계산을 구분한다.
    private boolean pending(VehicleEvent call) {
        var replan=call.getDetails().path("boardingReplan"); return replan.isObject() && replan.path("finished_at").isNull();
    }
    // 해당 노쇼에 연결된 작업의 배치가 노쇼 처리 이후 승인됐는지 확인한다.
    private boolean approvedReplan(VehicleEvent call) {
        var replan=call.getDetails().path("boardingReplan"); if(!replan.path("job_id").isNumber()) return false;
        return approved(call.getVoyageStopId()).stream().anyMatch(p->p.getJobId()!=null && p.getJobId()==replan.path("job_id").asLong()
                && p.getApprovedAt()!=null && !p.getApprovedAt().isBefore(instant(state(call).path("updated_at"))));
    }
    @Transactional
    // 승인된 배치에서 접수·계근이 끝난 첫 미처리 차량을 호출한다. 재계산 미승인·진입 차량이 있으면 진행하지 않는다.
    public void start(long actor,long stopId) {
        vesselActor(actor,stopId); var stop=lock(stopId); requireRamp(stop); var previous=calls(stopId);
        if(previous.stream().anyMatch(c->OPEN.contains(status(c)))) return;
        var pending=previous.stream().filter(this::pending).toList();
        if(pending.stream().anyMatch(c->!approvedReplan(c))) throw conflict("REPLAN_APPROVAL_REQUIRED","노쇼 반영 재배치안을 검증하고 확정해 주세요.");
        for(var call:pending) {
            ObjectNode replan=call.getDetails().path("boardingReplan").deepCopy();
            replan.put("finished_at",now().toString()); section(call,"boardingReplan",replan);
        }
        if(!"BOARDING".equals(stop.getStatus()) || !Boolean.TRUE.equals(stop.getBoardingAllowed()) || stop.getActualArrivalAt()==null || stop.getActualDepartureAt()!=null)
            throw conflict("STOP_NOT_BOARDING","현재 입항한 승선 기항지에서 호출을 시작해 주세요.");
        var entry=ship(stop,false).getEquipmentConfig().path("boardingEntry");
        if(!"CLOSED".equals(entry.path("state").asText()) || !String.valueOf(stopId).equals(entry.path("stopId").asText()))
            throw conflict("ENTRY_CLOSE_REQUIRED","실제 승선 호출 전 입장을 마감해 주세요.");
        var plan=approved(stopId).stream().max(Comparator.comparingLong(PlacementPlan::getId));
        if(plan.isEmpty()) throw conflict("APPROVED_PLACEMENT_REQUIRED","승인된 실제 배치안이 필요합니다.");
        var used=new HashSet<Long>(); previous.forEach(c->used.add(c.getReservationVehicleId()));
        var rows=placements.findByPlacementPlanId(plan.get().getId()).stream().filter(p->p.getLoadingOrder()!=null)
                .sorted(Comparator.comparingInt(p->p.getLoadingOrder())).toList();
        for(var row:rows) {
            if(used.contains(row.getReservationVehicleId())) continue;
            var vehicle=vehicles.findById(row.getReservationVehicleId()).orElseThrow();
            var booking=reservations.findById(vehicle.getReservationId()).orElseThrow();
            if(booking.getBoardingStopId()!=stopId || !Set.of("CONFIRMED","PARTIALLY_CANCELLED").contains(booking.getStatus())
                    || !"CHECKED_IN".equals(vehicle.getStatus()) || vehicle.getActualWeightKg()==null || "TEMP_EXIT".equals(vehicle.getYardState())) continue;
            var at=now(); var event=VehicleEvent.createForAdmin();
            event.setEventType("TTS_CALL"); event.setVoyageId(stop.getVoyageId()); event.setVoyageStopId(stopId);
            event.setReservationVehicleId(vehicle.getId()); event.setActorId(actor); event.setPlacementPlanId(plan.get().getId());
            event.setOccurredAt(at); event.setIdempotencyKey("boarding-call:"+stopId+":"+vehicle.getId()); records.saveAndFlush(event);
            section(event,"boarding",object().put("id",event.getId()).put("voyage_stop_id",stopId).put("reservation_vehicle_id",vehicle.getId())
                    .put("actor_id",actor).put("loading_order",row.getLoadingOrder()).put("plate_number",vehicle.getPlateNumber())
                    .put("called_at",at.toString()).put("status","CALLED").put("next_at",at.plusSeconds(60).toString()).put("updated_at",at.toString()));
            section(event,"boardingPlaybacks",JsonNodeFactory.instance.arrayNode()); records.flush(); return;
        }
    }
    @Transactional
    // 명세의 skip은 호출 보류다. 차량을 노쇼로 만들지 않으며 추후 recall로 다시 안내할 수 있다.
    public void action(long actor,long stop,long id,boolean skip) {
        vesselActor(actor,stop); var target=lock(stop); requireRamp(target); var call=call(stop,id);
        if(skip) {
            if("SKIPPED".equals(status(call)) && !pending(call)) return;
            if(!SPEAKING.contains(status(call)) && !"NO_SHOW_ALERTED".equals(status(call)))
                throw conflict("CALL_CLOSED","진입·선적 완료 차량은 건너뛸 수 없습니다.");
            transition(call,"SKIPPED",now(),false); records.flush(); start(actor,stop); return;
        }
        var vehicle=vehicles.findById(call.getReservationVehicleId()).orElseThrow();
        if(!"CHECKED_IN".equals(vehicle.getStatus()) || pending(call) || "BOARDED".equals(status(call)) || "ENTERED".equals(status(call)))
            throw conflict("CALL_CLOSED","접수 완료된 미선적 차량만 재호출할 수 있습니다.");
        if(calls(stop).stream().anyMatch(c->callId(c)!=id && OPEN.contains(status(c))))
            throw conflict("CALL_ACTIVE","현재 호출 차량을 먼저 처리해 주세요.");
        var plan=approved(stop).stream().filter(p->placements.findByPlacementPlanIdAndReservationVehicleId(p.getId(),vehicle.getId()).isPresent())
                .max(Comparator.comparingLong(PlacementPlan::getId)).orElseThrow(()->conflict("APPROVED_PLACEMENT_REQUIRED","승인 배치에 포함된 차량만 재호출할 수 있습니다."));
        call.setPlacementPlanId(plan.getId());
        ObjectNode data=state(call).deepCopy();
        data.put("loading_order",placements.findByPlacementPlanIdAndReservationVehicleId(plan.getId(),vehicle.getId()).orElseThrow().getLoadingOrder());
        section(call,"boarding",data); transition(call,"CALLED",now(),true);
    }
    @Transactional
    // 현장 확인은 호출을 재개하고, 노쇼는 차량 상태와 재계산 대기 정보를 같은 트랜잭션에 저장한다.
    public void fieldDecision(long actor,long stop,long id,boolean noShow) {
        authorize(actor,stop); if(scope.role(actor)!=AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        var target=lock(stop); var call=call(stop,id);
        if(noShow && "NO_SHOW".equals(vehicles.findById(call.getReservationVehicleId()).orElseThrow().getStatus()) && "SKIPPED".equals(status(call))) return;
        if(!OPEN.contains(status(call)) || "ENTERED".equals(status(call))) throw conflict("CALL_CLOSED","이미 종료되었거나 진입한 호출입니다.");
        if(noShow) {
            if(!"NO_SHOW_ALERTED".equals(status(call))) throw conflict("CALL_NOT_ALERTED","재호출 안내가 끝난 후 노쇼를 확정해 주세요.");
            var vehicle=vehicles.findByIdForUpdate(call.getReservationVehicleId()).orElseThrow();
            if(!Set.of("RESERVED","CHECKED_IN").contains(vehicle.getStatus())) throw conflict("VEHICLE_STATE_CHANGED","이미 차량 상태가 변경되었습니다.");
            vehicle.setStatus("NO_SHOW"); transition(call,"SKIPPED",now(),false);
            ObjectNode replan=object().put("call_id",id).put("actor_id",call.getActorId()).put("stop_id",stop);
            replan.putNull("job_id").putNull("finished_at"); section(call,"boardingReplan",replan);
        } else { requireRamp(target); transition(call,"CALLED",now(),true); }
        section(call,"boardingDecision",object().put("actor_id",actor).put("no_show",noShow).put("recorded_at",now().toString()));
        members.readBoardingNotification(notificationId(id),now().toString());
        if(noShow) publisher.publishEvent(new DecisionRecorded(stop,call.getActorId(),true));
    }
    private static String notificationId(long id) { return UUID.nameUUIDFromBytes(("boarding-call-"+id).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(); }
    // 기존 회원 알림 배열에 선박 담당자와 현재 기항지 현장 담당자의 알림을 중복 없이 추가한다.
    private void notify(long stop,long actor,String id,String type,String title) {
        var recipients=new TreeSet<Long>(); recipients.add(actor);
        assignments.findByVoyageStopId(stop).stream().filter(a->a.getEndedAt()==null).forEach(a->recipients.add(a.getMemberId()));
        String at=now().toString(); recipients.forEach(member->members.appendBoardingNotification(member,stop,id,type,title,at));
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    // 원래 처리와 분리된 트랜잭션으로 추천 성공·실패를 담당자에게 알린다.
    public void notifyReplan(long stop,long actor,boolean success) {
        notify(stop,actor,UUID.randomUUID().toString(),success ? "BOARDING_REPLAN_READY" : "BOARDING_REPLAN_FAILED",
                success ? "노쇼 반영 재배치 초안이 생성되었습니다. 검증 후 확정해 주세요." : "노쇼 반영 재배치 추천에 실패했습니다. 다시 실행해 주세요.");
    }
    // 연결된 재계산 배치가 승인된 기항지만 자동 호출 재개 대상으로 반환한다.
    public List<Resume> resumableStops() {
        return records.findPendingBoardingReplans().stream().filter(this::approvedReplan)
                .map(c->new Resume(c.getVoyageStopId(),c.getDetails().path("boardingReplan").path("actor_id").asLong())).distinct().toList();
    }
    public List<Long> activeIds() { return records.findActiveBoardingCalls().stream().map(BoardingCallService::callId).toList(); }
    @Transactional
    // 스케줄러가 번호판 확인 또는 60초 재안내를 처리한다. 음성 재생 권한이 유효하면 다음 단계로 넘기지 않는다.
    public boolean advance(long id) {
        var stopId=records.findBoardingStop(id); if(stopId.isEmpty()) return false;
        var stop=lock(stopId.get()); var call=call(stopId.get(),id); if(!SPEAKING.contains(status(call))) return false;
        authorize(call.getActorId(),stop.getId()); requireRamp(stop);
        if(!loadingCameras.isEmpty()) {
            var logs=plates.findBoardingRecognitions(stop.getId(),call.getReservationVehicleId(),instant(state(call).path("called_at")),
                    normalized(state(call).path("plate_number").asText()),PageRequest.of(0,20));
            for(var log:logs) if(loadingCameras.contains(log.getCameraId()) && matches(call,log)) {
                match(call,log,call.getActorId()); transition(call,"ENTERED",now(),false); return false;
            }
        }
        var at=now(); if(instant(state(call).path("next_at")).isAfter(at)) return false;
        for(var playback:call.getDetails().path("boardingPlaybacks"))
            if(playback.path("phase").asText().equals(status(call)) && playback.path("completed_at").isNull()
                    && instant(playback.path("called_at")).equals(instant(state(call).path("called_at"))) && instant(playback.path("lease_until")).isAfter(at)) return false;
        String next=BoardingCallPhase.valueOf(status(call)).onTimeout().name(); transition(call,next,at,false);
        if("NO_SHOW_ALERTED".equals(next)) notify(stop.getId(),call.getActorId(),notificationId(id),"BOARDING_NO_SHOW",
                state(call).path("plate_number").asText()+" 차량이 3회 재호출 후에도 미입장했습니다.");
        return false;
    }
    @Transactional
    public void continueAfter(long id) { var stop=records.findBoardingStop(id).orElseThrow(); var call=call(stop,id); start(call.getActorId(),stop); }
    @Transactional
    // 기존 마감 시각 제약을 유지하며 입장을 마감하고 기존 장비 JSON에 기항지별 마감 사실을 기록한다.
    public void closeEntry(long actor,long stopId) {
        vesselActor(actor,stopId); var stop=lock(stopId);
        if(!"BOARDING".equals(stop.getStatus()) || stop.getActualArrivalAt()==null || stop.getActualDepartureAt()!=null)
            throw conflict("STOP_NOT_BOARDING","승선 준비 중인 현재 기항지에서 입장을 마감해 주세요.");
        Instant deadline=now();
        for(var existing:Arrays.asList(stop.getReservationDeadlineAt(),stop.getBoardingDeadlineAt(),stop.getScheduledDepartureAt()))
            if(existing!=null && existing.isBefore(deadline)) deadline=existing;
        stop.setReservationDeadlineAt(deadline);
        var ship=ship(stop,true); ObjectNode equipment=ship.getEquipmentConfig().deepCopy();
        equipment.set("boardingEntry",object().put("state","CLOSED").put("stopId",String.valueOf(stopId)).put("confirmedBy",actor).put("confirmedAt",now().toString()));
        ship.setEquipmentConfig(equipment);
    }
    @Transactional
    // 실제 개방·폐쇄 확인을 기존 장비 JSON에 기록한다. 물리 장비 구동 명령은 아니며 개방 확인 후 호출을 시작한다.
    public void ramp(long actor,long stopId,boolean open) {
        vesselActor(actor,stopId); var stop=lock(stopId);
        if(stop.getActualArrivalAt()==null || stop.getActualDepartureAt()!=null || !Set.of("BOARDING","ARRIVED").contains(stop.getStatus()))
            throw conflict("VESSEL_NOT_AT_STOP","현재 입항한 기항지에서 확인해 주세요.");
        if(!open && calls(stopId).stream().anyMatch(c->"ENTERED".equals(status(c)))) throw conflict("PARKING_CONFIRMATION_REQUIRED","진입 차량의 주차 완료를 먼저 확인해 주세요.");
        var ship=ship(stop,true); ObjectNode equipment=ship.getEquipmentConfig().deepCopy();
        equipment.set("boardingRamp",object().put("state",open ? "OPEN" : "CLOSED").put("stopId",String.valueOf(stopId)).put("confirmedBy",actor).put("confirmedAt",now().toString()));
        ship.setEquipmentConfig(equipment);
        // 하선·배치 준비를 위해 램프만 먼저 열 수 있다. 실제 호출의 선행 조건은 start가 검사한다.
        var entry=equipment.path("boardingEntry");
        if(open && "BOARDING".equals(stop.getStatus()) && !approved(stopId).isEmpty()
                && "CLOSED".equals(entry.path("state").asText()) && String.valueOf(stopId).equals(entry.path("stopId").asText())) start(actor,stopId);
    }
    // 현재 호출 이후의 같은 기항지·번호판·예약 차량·허용 카메라에서 성공한 승선 인식만 인정한다.
    private boolean matches(VehicleEvent call,PlateLog log) {
        return Objects.equals(log.getVoyageStopId(),call.getVoyageStopId()) && "SUCCESS".equals(log.getStatus()) && "LOADING".equals(log.getRecognitionType())
                && log.getRecognizedAt()!=null && !log.getRecognizedAt().isBefore(instant(state(call).path("called_at")))
                && (log.getReservationVehicleId()==null || Objects.equals(log.getReservationVehicleId(),call.getReservationVehicleId()))
                && normalized(state(call).path("plate_number").asText()).equals(normalized(log.getCorrectedPlateNumber()==null ? log.getPlateNumber() : log.getCorrectedPlateNumber()))
                && (loadingCameras.isEmpty() || loadingCameras.contains(log.getCameraId()));
    }
    // 번호판에 맞는 유효 예약이 하나일 때만 미연결 인식 로그를 해당 차량에 연결한다.
    private void match(VehicleEvent call,PlateLog log,long actor) {
        if(log.getReservationVehicleId()!=null) return;
        var ids=reservations.findByVoyageId(call.getVoyageId()).stream().filter(r->r.getBoardingStopId().equals(call.getVoyageStopId())
                && Set.of("CONFIRMED","PARTIALLY_CANCELLED").contains(r.getStatus())).map(r->r.getId()).collect(java.util.stream.Collectors.toSet());
        long count=vehicles.findByVoyageId(call.getVoyageId()).stream().filter(v->ids.contains(v.getReservationId()) && Set.of("RESERVED","CHECKED_IN","LOADED").contains(v.getStatus())
                && normalized(v.getPlateNumber()).equals(normalized(state(call).path("plate_number").asText()))).count();
        if(count!=1) throw conflict("AMBIGUOUS_PLATE","번호판과 예약 차량을 유일하게 연결할 수 없습니다.");
        log.setReservationVehicleId(call.getReservationVehicleId()); log.setMatchedAt(now()); log.setMatchedBy(actor);
    }
    @Transactional
    // 번호판 일치를 진입 상태로 기록한다. 주차 완료와 구분하므로 다음 차량을 바로 호출하지 않는다.
    public void recognize(long actor,long stop,long id,long plateLog) {
        vesselActor(actor,stop); var target=lock(stop); requireRamp(target); var call=call(stop,id);
        if(!OPEN.contains(status(call))) throw conflict("CALL_CLOSED","종료된 호출입니다.");
        var log=plates.findByIdForUpdate(plateLog).orElseThrow(()->conflict("PLATE_MISMATCH","인식 로그가 없습니다."));
        if(!matches(call,log)) throw conflict("PLATE_MISMATCH","현재 호출 차량의 진입 번호판 인식 결과가 필요합니다.");
        requireCallPlan(call); match(call,log,actor); transition(call,"ENTERED",now(),false);
    }
    // 호출 당시 승인한 배치가 유지돼야 안내 위치와 실제 선적 위치가 일치한다.
    private void requireCallPlan(VehicleEvent call) {
        var current=approved(call.getVoyageStopId()).stream().max(Comparator.comparingLong(PlacementPlan::getId));
        if(current.isEmpty() || !Objects.equals(current.get().getId(),call.getPlacementPlanId()))
            throw conflict("CALL_PLAN_CHANGED","배치안이 변경되었습니다. 현재 배치로 재호출해 주세요.");
    }

    @Transactional
    // 추가 park 경로와 명세의 load 경로는 아래 같은 완료 처리를 사용한다.
    public void park(long actor,long stop,long id) {
        vesselActor(actor,stop); lock(stop); var call=call(stop,id);
        if("BOARDED".equals(status(call))) return;
        if(!"ENTERED".equals(status(call))) throw conflict("RECOGNITION_REQUIRED","번호판 확인 후 주차 완료를 처리해 주세요.");
        complete(VehicleOperation.LOAD,actor,call.getReservationVehicleId(),stop,"boarding-call-"+id,null);
    }

    @Transactional
    public Object unload(long actor,long stop,long vehicle,long log) {
        return complete(VehicleOperation.UNLOAD,actor,vehicle,stop,"unloading-vehicle-"+vehicle+"-stop-"+stop,log);
    }

    @Transactional
    // 기존 load/unload 주소·본문·응답을 유지한다. 호출 기반 운항은 순서·램프·인식 검사도 함께 적용한다.
    public VehicleCompletion complete(VehicleOperation operation,long actor,long vehicleId,long stopId,String key,Long plateLogId) {
        vesselActor(actor,stopId);
        var stop=lock(stopId);
        // 같은 요청 키 재시도는 원래 결과를 반환하고 다음 차량을 중복 호출하지 않는다.
        if(records.findByIdempotencyKey(key).isPresent())
            return operations.complete(operation,actor,vehicleId,stopId,key);
        var vehicle=vehicles.findById(vehicleId).orElseThrow();
        var booking=reservations.findById(vehicle.getReservationId()).orElseThrow();
        boolean loading=operation==VehicleOperation.LOAD;
        if(!Objects.equals(loading ? booking.getBoardingStopId() : booking.getAlightingStopId(),stopId))
            throw conflict("WRONG_VOYAGE_STOP","예약에 지정된 승하선 기항지에서 처리해 주세요.");
        var history=records.findByVoyageId(vehicle.getVoyageId()).stream().filter(e->state(e).isObject()).toList();
        var call=history.stream().filter(e->e.getVoyageStopId()==stopId && e.getReservationVehicleId()==vehicleId).findFirst().orElse(null);
        boolean managed=!history.isEmpty() || ship(stop,false).getEquipmentConfig().path("boardingEntry").path("stopId").asText().equals(String.valueOf(stopId));
        if(managed || plateLogId!=null) {
            requireRamp(stop);
            if(stop.getActualArrivalAt()==null || stop.getActualDepartureAt()!=null)
                throw conflict("VESSEL_NOT_AT_STOP","현재 입항한 기항지에서만 처리할 수 있습니다.");
            if(loading) {
                if(call==null || !OPEN.contains(status(call))) throw conflict("BOARDING_CALL_REQUIRED","현재 호출된 차량만 선적할 수 있습니다.");
                if(calls(stopId).stream().anyMatch(c->callId(c)!=callId(call) && OPEN.contains(status(c))))
                    throw conflict("CALL_ORDER_MISMATCH","현재 호출 차량의 선적 순서를 확인해 주세요.");
                requireCallPlan(call);
            }
            Instant since=loading ? instant(state(call).path("called_at")) : stop.getActualArrivalAt();
            PlateLog log;
            if(plateLogId!=null) log=plates.findByIdForUpdate(plateLogId).orElseThrow(()->conflict("PLATE_MISMATCH","인식 로그가 없습니다."));
            else log=plates.findTransferRecognitions(stopId,vehicleId,loading ? "LOADING" : "UNLOADING",since,normalized(vehicle.getPlateNumber()),PageRequest.of(0,20))
                    .stream().filter(p->!loading || loadingCameras.isEmpty() || loadingCameras.contains(p.getCameraId()))
                    .findFirst().orElseThrow(()->conflict("RECOGNITION_REQUIRED","현재 차량의 성공한 승하선 번호판 확인이 필요합니다."));
            if(!Objects.equals(log.getVoyageStopId(),stopId) || !Objects.equals(log.getVoyageId(),vehicle.getVoyageId())
                    || !"SUCCESS".equals(log.getStatus()) || !(loading ? "LOADING" : "UNLOADING").equals(log.getRecognitionType())
                    || log.getRecognizedAt()==null || log.getRecognizedAt().isBefore(since)
                    || log.getReservationVehicleId()!=null && log.getReservationVehicleId()!=vehicleId
                    || !normalized(vehicle.getPlateNumber()).equals(normalized(log.getCorrectedPlateNumber()==null ? log.getPlateNumber() : log.getCorrectedPlateNumber())))
                throw conflict("PLATE_MISMATCH","예약 차량·기항지·인식 시각이 일치하지 않습니다.");
            if(loading) { if(!matches(call,log)) throw conflict("PLATE_MISMATCH","현재 승선 호출과 일치하지 않습니다."); match(call,log,actor); }
        }
        var result=operations.complete(operation,actor,vehicleId,stopId,key);
        if(loading && call!=null) {
            transition(call,"BOARDED",now(),false); records.flush(); start(actor,stopId);
        }
        return result;
    }

    @Transactional
    // 호출 시각·단계별로 한 화면에만 30초 재생 권한을 준다. 완료된 재생과 다른 화면의 완료 요청을 거절한다.
    public Map<String,Object> playback(long actor,long stop,long id,Playback request,boolean completed) {
        vesselActor(actor,stop); var target=lock(stop); requireRamp(target);
        if(request==null || request.calledAt()==null || request.ownerId()==null || !SPEAKING.contains(Objects.toString(request.phase(),"")))
            throw new AdminRequestException(HttpStatus.BAD_REQUEST,"INVALID_PLAYBACK","호출 시각, 단계, 화면 식별자가 필요합니다.");
        var call=call(stop,id);
        if(!request.phase().equals(status(call)) || !request.calledAt().equals(instant(state(call).path("called_at")))) throw conflict("STALE_PLAYBACK","현재 호출 단계가 변경되었습니다.");
        var history=JsonNodeFactory.instance.arrayNode(); for(var row:call.getDetails().path("boardingPlaybacks")) history.add(row.deepCopy());
        ObjectNode entry=null;
        for(var row:history) if(row.path("phase").asText().equals(request.phase()) && instant(row.path("called_at")).equals(request.calledAt())) entry=(ObjectNode)row;
        var at=now();
        if(completed) {
            if(entry==null || entry.hasNonNull("completed_at") || !request.ownerId().toString().equals(entry.path("owner_id").asText()) || !instant(entry.path("lease_until")).isAfter(at)) return Map.of("accepted",false);
            entry.put("completed_at",at.toString());
        } else {
            if(entry!=null && (entry.hasNonNull("completed_at") || instant(entry.path("lease_until")).isAfter(at))) return Map.of("accepted",false);
            if(entry==null) { entry=history.addObject(); entry.put("call_id",id).put("called_at",request.calledAt().toString()).put("phase",request.phase()).putNull("completed_at"); }
            entry.put("owner_id",request.ownerId().toString()).put("lease_until",at.plusSeconds(30).toString());
        }
        section(call,"boardingPlaybacks",history); ObjectNode data=state(call).deepCopy();
        Instant next=at.plusSeconds(completed ? 60 : 30); if(completed || instant(data.path("next_at")).isBefore(next)) data.put("next_at",next.toString());
        section(call,"boarding",data); return Map.of("accepted",true);
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    // 노쇼 대기 기록을 실제로 성공한 기존 placement_jobs 작업과 연결한다.
    public void linkReplan(long stop,long jobId) {
        lock(stop); var job=jobs.findById(jobId).orElseThrow();
        if(job.getVoyageStopId()!=stop || !"SUCCEEDED".equals(job.getStatus())) throw conflict("INVALID_REPLAN_JOB","기항지의 완료된 배치 작업이 필요합니다.");
        for(var call:calls(stop)) if(pending(call) && !call.getDetails().path("boardingReplan").path("job_id").isNumber()) {
            ObjectNode replan=call.getDetails().path("boardingReplan").deepCopy(); replan.put("job_id",jobId); section(call,"boardingReplan",replan);
        }
    }
    @Transactional
    // 실패한 재계산을 다시 요청한다. 이전 작업 연결 정보는 이력에 보존한다.
    public void retryReplan(long actor,long stop) {
        vesselActor(actor,stop); lock(stop); var pending=calls(stop).stream().filter(this::pending).toList();
        if(pending.isEmpty()) throw conflict("NO_PENDING_REPLAN","대기 중인 노쇼 재배치가 없습니다.");
        for(var call:pending) {
            var attempts=JsonNodeFactory.instance.arrayNode(); for(var prior:call.getDetails().path("boardingReplanAttempts")) attempts.add(prior.deepCopy());
            attempts.add(call.getDetails().path("boardingReplan").deepCopy()); section(call,"boardingReplanAttempts",attempts);
            ObjectNode replan=call.getDetails().path("boardingReplan").deepCopy(); replan.putNull("job_id").put("actor_id",actor); section(call,"boardingReplan",replan);
        }
        publisher.publishEvent(new DecisionRecorded(stop,actor,true));
    }
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void replanFailed(long stop,String code) {
        lock(stop);
        for(var call:calls(stop)) if(pending(call)) {
            ObjectNode replan=call.getDetails().path("boardingReplan").deepCopy();
            replan.put("error_code",code).put("failed_at",now().toString()); section(call,"boardingReplan",replan);
        }
    }
}
