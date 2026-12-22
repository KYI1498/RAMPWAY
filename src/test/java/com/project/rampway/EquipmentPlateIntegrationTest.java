package com.project.rampway;

import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.admin.service.PlateLogService;
import com.project.rampway.plates.admin.service.AiPlateImportService;
import com.project.rampway.plates.admin.dto.AiPlateImport;
import com.project.rampway.plates.admin.service.PlateRecognitionService;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.ports.admin.service.AdminPortService;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.vessels.admin.service.AdminVesselService;
import jakarta.persistence.EntityManager;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// 실제 PostgreSQL 스키마에서만 실행하며 모든 변경은 테스트 종료 시 롤백한다.
@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "RAMPWAY_EQUIPMENT_DB", matches = "true")
class EquipmentPlateIntegrationTest {
    @TestConfiguration
    static class NoBackgroundTasks {
        // 검증 중 예약·결제 관련 스케줄러가 실행되지 않도록 한다.
        @Bean(name = "taskScheduler")
        TaskScheduler scheduler() {
            return mock(TaskScheduler.class);
        }
    }

    @Autowired AdminPortService ports;
    @Autowired AdminVesselService vessels;
    @Autowired PlateLogRepository plateLogs;
    @Autowired ObjectMapper json;
    @Autowired EntityManager entities;
    @Autowired JdbcTemplate jdbc;
    @Autowired WebApplicationContext web;
    @Autowired PlacementService placement;
    @Autowired com.project.rampway.boarding.service.BoardingCallService boarding;
    @Autowired com.project.rampway.voyages.admin.service.VoyageOperationService voyageOperations;
    @Autowired com.project.rampway.reservations.admin.service.FieldOperationService fieldOperations;
    @Autowired com.project.rampway.reservations.admin.service.OnsiteFareService onsiteFares;
    @Autowired org.springframework.security.crypto.password.PasswordEncoder passwords;
    @Autowired com.project.rampway.voyages.repository.VoyageRepository voyageRepository;
    private org.springframework.test.web.servlet.MockMvc boardingMvc;
    private String vesselToken;
    @Autowired org.springframework.transaction.PlatformTransactionManager transactionManager;

    @Test
    void statusBoardSupportsAllOptionalDateAndDeparturePortCombinations() {
        var page=org.springframework.data.domain.PageRequest.of(0,10);
        var day=java.time.LocalDate.of(2026,1,1);
        for(var result:List.of(voyageRepository.findStatusBoard(null,null,page),voyageRepository.findStatusBoard(day,null,page),
                voyageRepository.findStatusBoard(null,910001L,page),voyageRepository.findStatusBoard(day,910001L,page)))
            assertTrue(result.stream().anyMatch(v->v.getId()==910001));
        assertTrue(voyageRepository.findStatusBoard(null,910002L,page).isEmpty());
    }

    @Test
    @Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void boardingNoShowReplanAndDischargeThroughAdminBackend() throws Exception {
        resetBoardingFixture();
        long actor=910003, field=910004, stop=910001;
        assertEquals(0,jdbc.queryForObject("select count(*) from information_schema.tables where table_schema='public' and table_name in ('boarding_calls','boarding_playbacks','boarding_replans')",Integer.class));
        boardingMvc=MockMvcBuilders.webAppContextSetup(web).addFilters(web.getBean("springSecurityFilterChain",Filter.class)).build();
        jdbc.update("update members set password_hash=? where id in (910003,910004)",passwords.encode("Boarding-demo-2026!"));
        vesselToken=login("vesselmanager");
        String fieldToken=login("fieldmanager");
        jdbc.update("update voyages set status='BOARDING' where id=910001");
        jdbc.update("update voyage_stops set status='BOARDING',scheduled_arrival_at=now()-interval '2 minutes',scheduled_departure_at=now()+interval '1 hour',actual_arrival_at=now()-interval '1 minute',boarding_allowed=true,alighting_allowed=true where id=?",stop);
        jdbc.update("update voyage_stops set alighting_allowed=true where id=910002");
        jdbc.update("update ports set equipment_config='{\"scales\":[{\"code\":\"DEMO-SCALE\"}]}'::jsonb where id=910001");
        for(var vehicle:jdbc.queryForList("select id,plate_number from reservation_vehicles where voyage_id=910001")) {
            long id=((Number)vehicle.get("id")).longValue();
            long entry=plateLog(id,stop,(String)vehicle.get("plate_number"),"ENTRY");
            var request=new com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest(stop,null,null,entry);
            fieldOperations.perform(field,id,"check-in-"+id,com.project.rampway.reservations.admin.service.FieldOperationService.Action.CHECK_IN,request);
            fieldOperations.perform(field,id,"scale-"+id,com.project.rampway.reservations.admin.service.FieldOperationService.Action.SCALE_ASSIGN,
                    new com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest(stop,null,"DEMO-SCALE",null));
            fieldOperations.perform(field,id,"weigh-"+id,com.project.rampway.reservations.admin.service.FieldOperationService.Action.WEIGH,
                    new com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest(stop,new java.math.BigDecimal("2000"),null,null));
            fieldOperations.perform(field,id,"release-"+id,com.project.rampway.reservations.admin.service.FieldOperationService.Action.SCALE_RELEASE,
                    new com.project.rampway.reservations.admin.service.FieldOperationService.VehicleRequest(stop,null,null,null));
        }
        // 명세의 배치 추천 API는 입장 마감 전에도 사전 검토용으로 사용할 수 있다.
        assertFalse(placement.recommend(actor,stop,PlacementService.Mode.FINAL).path("candidates").isEmpty());
        boarding.closeEntry(actor,stop);
        var onsiteBooking=new com.project.rampway.reservations.admin.dto.OnsiteBooking.Booking(910001L,910001L,910002L,
                "Synthetic booker","01012345678","demo@example.invalid",List.of(new com.project.rampway.reservations.admin.dto.OnsiteBooking.PassengerInput(
                "Synthetic passenger",java.time.LocalDate.of(1990,1,1),"ADULT",910001L)),List.of(),null);
        assertEquals("RESERVATION_CLOSED",assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                ()->onsiteFares.price(onsiteBooking,false)).code());
        var candidate=placement.recommend(actor,stop,PlacementService.Mode.FINAL).path("candidates").get(0);
        approve(candidate);
        assertThrows(RuntimeException.class,()->boarding.start(actor,stop));
        boardingMvc.perform(put("/api/admin/voyage-stops/910001/ramp").header("Authorization","Bearer "+fieldToken)
                .contentType("application/json").content("{\"open\":true}")).andExpect(status().isForbidden());
        boardingMvc.perform(put("/api/admin/voyage-stops/910001/ramp").header("Authorization","Bearer "+vesselToken)
                .contentType("application/json").content("{\"open\":true}")).andExpect(status().isOk());
        var first=boarding.list(actor,stop).get(0);
        long firstCall=first.id(), firstVehicle=first.vehicleId();
        assertThrows(RuntimeException.class,()->boarding.park(actor,stop,firstCall));
        var changedPlan=placement.recommend(actor,stop,PlacementService.Mode.FINAL).path("candidates").get(0);
        assertEquals("BOARDING_IN_PROGRESS",assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->approve(changedPlan)).code());
        boardingMvc.perform(put("/api/admin/voyage-stops/910001/ramp").header("Authorization","Bearer "+vesselToken)
                .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        boardingMvc.perform(get("/api/admin/voyage-stops/910001/boarding-calls?view=STATUS").header("Authorization","Bearer "+vesselToken))
                .andExpect(status().isOk());
        var owner=java.util.UUID.randomUUID();
        var when=first.calledAt();
        var playback=new com.project.rampway.boarding.dto.BoardingCallDto.Playback(when,"CALLED",owner);
        assertEquals(true,boarding.playback(actor,stop,firstCall,playback,false).get("accepted"));
        assertEquals(false,boarding.playback(actor,stop,firstCall,new com.project.rampway.boarding.dto.BoardingCallDto.Playback(when,"CALLED",java.util.UUID.randomUUID()),false).get("accepted"));
        assertEquals(true,boarding.playback(actor,stop,firstCall,playback,true).get("accepted"));
        assertEquals(false,boarding.playback(actor,stop,firstCall,playback,false).get("accepted"));
        assertThrows(RuntimeException.class,()->boarding.ramp(field,stop,true));
        long otherVehicle=jdbc.queryForObject("select min(id) from reservation_vehicles where voyage_id=910001 and id<>?",Long.class,firstVehicle);
        boardingMvc.perform(patch("/api/reservation-vehicles/"+otherVehicle+"/load").header("Authorization","Bearer "+vesselToken)
                .header("Idempotency-Key","out-of-order").contentType("application/json").content("{\"voyageStopId\":910001}"))
                .andExpect(status().isConflict());
        confirmVehicle(actor,stop,first);
        assertEquals("STALE_PLAYBACK",assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                ()->boarding.playback(actor,stop,firstCall,playback,false)).code());
        String fixed=jdbc.queryForObject("select actual_position::text from reservation_vehicles where id=?",String.class,firstVehicle);
        var fixedPosition=json.readTree(fixed);
        String positionUrl="/api/reservation-vehicles/"+firstVehicle+"/actual-positions";
        var positionBody=json.createObjectNode().put("voyageStopId",stop).put("deckId",fixedPosition.path("deckId").asLong())
                .put("xMm",fixedPosition.path("xMm").asInt()).put("yMm",fixedPosition.path("yMm").asInt()).put("rotationDeg",0);
        boardingMvc.perform(post(positionUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","same-position")
                .contentType("application/json").content(positionBody.toString())).andExpect(status().isOk());
        fixed=jdbc.queryForObject("select actual_position::text from reservation_vehicles where id=?",String.class,firstVehicle);
        positionBody.put("xMm",12801);
        boardingMvc.perform(post(positionUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","bad-position")
                .contentType("application/json").content(positionBody.toString())).andExpect(status().isConflict());
        for(int missing=0;missing<2;missing++) {
            var second=boarding.list(actor,stop).stream().filter(c->"CALLED".equals(c.status())).findFirst().orElseThrow();
            long secondCall=second.id(), noShow=second.vehicleId();
            for(int i=0;i<4;i++) {
                jdbc.update("update vehicle_events set details=jsonb_set(details,'{boarding,next_at}',to_jsonb(now()-interval '1 second')) where event_type='TTS_CALL' and details->'boarding'->>'id'=cast(? as text)",secondCall);
                boarding.advance(secondCall);
            }
            assertFalse(boarding.notifications(field).isEmpty());
            Long temporarilyInvalid=null;
            if(missing==0) {
                temporarilyInvalid=jdbc.queryForObject("select min(id) from reservation_vehicles where voyage_id=910001 and status='CHECKED_IN' and id<>?",Long.class,noShow);
                jdbc.update("update reservation_vehicles set vehicle_model_id=null where id=?",temporarilyInvalid);
            }
            boardingMvc.perform(post("/api/admin/voyage-stops/910001/boarding-calls/"+secondCall+"/no-show")
                    .header("Authorization","Bearer "+fieldToken)).andExpect(status().isOk());
            if(missing==0) {
                // 추천 실패가 노쇼 사실을 되돌리지 않고 재시도 후 같은 흐름을 이어가는지 확인한다.
                assertEquals("FAILED",boarding.status(actor,stop).replanState());
                jdbc.update("update reservation_vehicles set vehicle_model_id=910001 where id=?",temporarilyInvalid);
                boardingMvc.perform(post("/api/admin/voyage-stops/910001/boarding-replans/retry")
                        .header("Authorization","Bearer "+vesselToken)).andExpect(status().isOk());
            }
            boardingMvc.perform(post("/api/admin/voyage-stops/910001/boarding-calls/"+secondCall+"/no-show")
                    .header("Authorization","Bearer "+fieldToken)).andExpect(status().isOk());
            assertEquals("NO_SHOW",jdbc.queryForObject("select status from reservation_vehicles where id=?",String.class,noShow));
            assertThrows(RuntimeException.class,()->boarding.start(actor,stop));
            Long replanJob=jdbc.queryForObject("select (details->'boardingReplan'->>'job_id')::bigint from vehicle_events where event_type='TTS_CALL' and details->'boarding'->>'id'=cast(? as text)",Long.class,secondCall);
            assertNotNull(replanJob);
            long plan=jdbc.queryForObject("select id from placement_plans where job_id=? order by id limit 1",Long.class,replanJob);
            var replanned=placement.detail(actor,plan);
            assertEquals(0,jdbc.queryForObject("select count(*) from vehicle_placements where placement_plan_id=? and reservation_vehicle_id=?",Integer.class,plan,noShow));
            assertTrue(jdbc.queryForObject("select is_fixed from vehicle_placements where placement_plan_id=? and reservation_vehicle_id=?",Boolean.class,plan,firstVehicle));
            approve(replanned);
            boarding.start(actor,stop);
            assertNotNull(jdbc.queryForObject("select (details->'boardingReplan'->>'finished_at')::timestamptz from vehicle_events where event_type='TTS_CALL' and details->'boarding'->>'id'=cast(? as text)",java.sql.Timestamp.class,secondCall));
        }
        var third=boarding.list(actor,stop).stream().filter(c->"CALLED".equals(c.status())).findFirst().orElseThrow();
        // 기존 skip은 노쇼 확정 없이 호출을 보류하고, recall로 안전하게 다시 안내한다.
        String callUrl="/api/admin/voyage-stops/910001/boarding-calls/"+third.id();
        boardingMvc.perform(post(callUrl+"/skip").header("Authorization","Bearer "+vesselToken)).andExpect(status().isOk());
        assertEquals("CHECKED_IN",jdbc.queryForObject("select status from reservation_vehicles where id=?",String.class,third.vehicleId()));
        assertEquals("DEFERRED_VEHICLES_REMAIN",boarding.status(actor,stop).readiness());
        boardingMvc.perform(post(callUrl+"/recall").header("Authorization","Bearer "+vesselToken)).andExpect(status().isOk());
        confirmVehicle(actor,stop,third);
        assertEquals(fixed,jdbc.queryForObject("select actual_position::text from reservation_vehicles where id=?",String.class,firstVehicle));
        assertEquals(2,jdbc.queryForObject("select count(*) from reservation_vehicles where voyage_id=910001 and status='LOADED'",Integer.class));
        boarding.ramp(actor,stop,false);
        voyageOperations.transition(actor,910001,stop,com.project.rampway.voyages.admin.service.VoyageOperationService.Action.DEPART);
        voyageOperations.transition(actor,910001,910002,com.project.rampway.voyages.admin.service.VoyageOperationService.Action.ARRIVE);
        boarding.ramp(actor,910002,true);
        for(var vehicle:jdbc.queryForList("select id,plate_number from reservation_vehicles where voyage_id=910001 and status='LOADED'")) {
            long id=((Number)vehicle.get("id")).longValue();
            long log=plateLog(id,910002,(String)vehicle.get("plate_number"),"UNLOADING");
            String unloadUrl="/api/reservation-vehicles/"+id+"/unload";
            String body="{\"voyageStopId\":910002}";
            boardingMvc.perform(patch(unloadUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","demo-unload-"+id)
                    .contentType("application/json").content(body)).andExpect(status().isOk());
            boardingMvc.perform(patch(unloadUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","demo-unload-"+id)
                    .contentType("application/json").content(body)).andExpect(status().isOk());
        }
        assertEquals(0,jdbc.queryForObject("select count(*) from reservation_vehicles where voyage_id=910001 and actual_position is not null",Integer.class));
        assertEquals(0,placement.scene(actor,910002,null).path("vehicles").size());
        boarding.ramp(actor,910002,false);
        voyageOperations.transition(actor,910001,910002,com.project.rampway.voyages.admin.service.VoyageOperationService.Action.FINISH);
        assertEquals("COMPLETED",jdbc.queryForObject("select status from voyages where id=910001",String.class));
    }

    // 이미 만든 격리 DB에서 반복 실행한다. 실제 DB에서는 삭제·초기화를 허용하지 않는다.
    private void resetBoardingFixture() {
        String database=jdbc.queryForObject("select current_database()",String.class);
        assertTrue(database.matches("rampway_codex_it_[0-9_]+"));
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(tx->{
            jdbc.update("delete from vehicle_events where voyage_id=910001");
            jdbc.update("delete from plate_logs where voyage_id=910001 and id<>910001");
            jdbc.update("update placement_jobs set previous_plan_id=null where voyage_id=910001");
            jdbc.update("update placement_plans set previous_plan_id=null where voyage_id=910001");
            jdbc.update("delete from unplaced_vehicles where placement_plan_id in (select id from placement_plans where voyage_id=910001)");
            jdbc.update("delete from vehicle_placements where placement_plan_id in (select id from placement_plans where voyage_id=910001)");
            jdbc.update("delete from placement_plans where voyage_id=910001");
            jdbc.update("delete from placement_jobs where voyage_id=910001");
            jdbc.update("update reservation_vehicles set status='RESERVED',actual_weight_kg=null,checked_in_at=null,loaded_at=null,unloaded_at=null,actual_position=null,scale_code=null,yard_state=null,yard_space_code=null where voyage_id=910001");
            jdbc.update("update voyage_stops set status='SCHEDULED',actual_arrival_at=null,actual_departure_at=null,reservation_deadline_at=null,boarding_deadline_at=null where voyage_id=910001");
            jdbc.update("update voyages set status='SCHEDULED',actual_departure_at=null,actual_arrival_at=null where id=910001");
            jdbc.update("update vessels set equipment_config='{\"cameras\":[]}'::jsonb where id=910001");
        });
    }

    private void approve(tools.jackson.databind.JsonNode candidate) {
        placement.decide(910003,candidate.path("id").asLong(),new PlacementService.Decision(candidate.path("revision").asInt(),null),true);
    }

    private long plateLog(long vehicle,long stop,String plate,String type) {
        return jdbc.queryForObject("""
            insert into plate_logs(port_id,voyage_id,voyage_stop_id,reservation_vehicle_id,recognition_type,status,plate_number,recognized_at,camera_id,recognition_session_id,matched_at)
            select port_id,voyage_id,id,?,?,'SUCCESS',?,now(),'demo-ramp',gen_random_uuid()::text,now() from voyage_stops where id=? returning id
            """,Long.class,vehicle,type,plate,stop);
    }

    private String login(String loginId) throws Exception {
        var response=boardingMvc.perform(post("/api/admin/auth/login").contentType("application/json")
                .content(json.writeValueAsString(Map.of("loginId",loginId,"password","Boarding-demo-2026!"))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(response).path("accessToken").asText();
    }

    private void confirmVehicle(long actor,long stop,com.project.rampway.boarding.dto.BoardingCallDto.Call call) throws Exception {
        long id=call.id(),vehicle=call.vehicleId();
        String loadUrl="/api/reservation-vehicles/"+vehicle+"/load";
        String body="{\"voyageStopId\":"+stop+"}";
        boardingMvc.perform(patch(loadUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","demo-load-"+vehicle)
                .contentType("application/json").content(body)).andExpect(status().isConflict());
        long wrong=plateLog(vehicle,stop,"99가9999","LOADING");
        String url="/api/admin/voyage-stops/"+stop+"/boarding-calls/"+id;
        boardingMvc.perform(post(url+"/recognition").header("Authorization","Bearer "+vesselToken)
                .contentType("application/json").content("{\"plateLogId\":"+wrong+"}")).andExpect(status().isConflict());
        long log=plateLog(vehicle,stop,call.plateNumber(),"LOADING");
        boardingMvc.perform(post(url+"/recognition").header("Authorization","Bearer "+vesselToken)
                .contentType("application/json").content("{\"plateLogId\":"+log+"}")).andExpect(status().isOk());
        assertEquals("CHECKED_IN",jdbc.queryForObject("select status from reservation_vehicles where id=?",String.class,vehicle));
        assertThrows(RuntimeException.class,()->boarding.ramp(actor,stop,false));
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var results=pool.invokeAll(List.of(
                    ()->boardingMvc.perform(patch(loadUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","demo-load-"+vehicle)
                            .contentType("application/json").content(body)).andReturn().getResponse().getStatus(),
                    ()->boardingMvc.perform(patch(loadUrl).header("Authorization","Bearer "+vesselToken).header("Idempotency-Key","demo-load-"+vehicle)
                            .contentType("application/json").content(body)).andReturn().getResponse().getStatus()));
            for(var result:results) assertEquals(200,result.get(15,java.util.concurrent.TimeUnit.SECONDS));
        } finally { pool.shutdownNow(); }
        assertEquals(1,jdbc.queryForObject("select count(*) from vehicle_events where idempotency_key=?",Integer.class,"demo-load-"+vehicle));
        boardingMvc.perform(post(url+"/park").header("Authorization","Bearer "+vesselToken)).andExpect(status().isOk());
    }

    @Test
    void equipmentConfigRoundTripAndInvalidValues() throws Exception {
        long port = jdbc.queryForObject("select min(id) from ports", Long.class);
        long vessel = jdbc.queryForObject("select min(id) from vessels", Long.class);
        var input = json.readTree("{\"equipmentConfig\":{\"cameras\":[{\"id\":\"test\"}]}}");
        ports.write(port, input);
        vessels.write(vessel, input);
        entities.flush();
        entities.clear();
        assertEquals("test", ports.detail(port).path("equipmentConfig").path("cameras").get(0).path("id").asText());
        assertEquals("test", vessels.detail(vessel).path("equipmentConfig").path("cameras").get(0).path("id").asText());
        for (String value : List.of("null", "[]", "\"text\"")) {
            var invalid = json.readTree("{\"equipmentConfig\":" + value + "}");
            assertThrows(RuntimeException.class, () -> ports.write(port, invalid));
            assertThrows(RuntimeException.class, () -> vessels.write(vessel, invalid));
        }
    }

    @Test
    void storesCameraAndReturnsCrop() {
        // 기존 로그를 임시로 사용하며 권한 서비스는 이 저장 검증에서만 대체한다.
        var id = jdbc.queryForObject("select min(id) from plate_logs", Long.class);
        var log = plateLogs.findById(id).orElseThrow();
        String session = java.util.UUID.randomUUID().toString();
        log.setRecognitionSessionId(session);
        log.setCameraId(null);
        log.setPlateCrop(null);
        entities.flush();
        var scopes = mock(AdminScopeService.class);
        var recognition = mock(PlateRecognitionService.class);
        long stop = log.getVoyageStopId();
        when(recognition.stop(id)).thenReturn(stop);
        when(recognition.detail(id)).thenReturn(new HashMap<>());
        when(recognition.candidates(id)).thenReturn(Map.of("vehicles", List.of()));
        var service = new PlateLogService(scopes, recognition, plateLogs);
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        service.attachCrop(1, stop, session, "1", jpeg);
        entities.flush();
        entities.clear();
        var saved = plateLogs.findById(id).orElseThrow();
        assertEquals("1", saved.getCameraId());
        assertEquals("image/jpeg", saved.getPlateCropContentType());
        assertArrayEquals(jpeg, service.crop(1, id).bytes());
        verify(scopes).requireStop(1, stop, true);
        verify(scopes, atLeastOnce()).requireStop(1, stop, false);
    }

    @Test
    void unauthenticatedImportAndCropAreDenied() throws Exception {
        var security = web.getBean("springSecurityFilterChain", Filter.class);
        var mvc = MockMvcBuilders.webAppContextSetup(web).addFilters(security).build();
        mvc.perform(post("/api/admin/plate-logs/ai-import")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/plate-logs/1/crop")).andExpect(status().isUnauthorized());
    }

    @Test
    void readsAssignedVesselSceneFromDatabase() {
        // 실제 선박 관리자 배정과 항차를 찾아 3D 화면의 서버 응답을 검증한다.
        var assignments = jdbc.queryForList("""
                select a.member_id, s.id as stop_id, v.vessel_id
                from vessel_assignments a
                join members m on m.id = a.member_id
                join voyages v on v.vessel_id = a.vessel_id
                join voyage_stops s on s.voyage_id = v.id
                where a.ended_at is null and m.status = 'ACTIVE' and m.role = 'VESSEL_MANAGER'
                limit 1
                """);
        org.junit.jupiter.api.Assumptions.assumeFalse(assignments.isEmpty(), "활성 선박 관리자 배정이 없습니다.");
        var row = assignments.getFirst();
        var scene = placement.scene(((Number) row.get("member_id")).longValue(),
                ((Number) row.get("stop_id")).longValue(), null);
        assertEquals(((Number) row.get("vessel_id")).longValue(), scene.path("vesselId").asLong());
        assertTrue(scene.path("vessel").isObject());
        assertTrue(scene.path("decks").isArray());
        assertTrue(scene.path("vehicles").isArray());
    }

    @Test
    void decodesAiCameraResult() throws Exception {
        // 외부 AI 대신 로컬 응답을 사용하여 카메라 식별자와 JPEG 전달을 확인한다.
        var server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        byte[] jpeg = {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xd9};
        String session = java.util.UUID.randomUUID().toString();
        String body = """
                {"cameraId":"1","results":[{"sessionId":"%s","status":"confirmed",
                "plate":"12가3456","plateCropContentType":"image/jpeg","plateCropBase64":"%s"}]}
                """.formatted(session, java.util.Base64.getEncoder().encodeToString(jpeg));
        server.createContext("/api/cameras/1/results", exchange -> {
            byte[] bytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var output = exchange.getResponseBody()) { output.write(bytes); }
        });
        server.start();
        try {
            var scopes = mock(AdminScopeService.class);
            var logs = mock(PlateLogService.class);
            when(logs.attachCrop(eq(1L), eq(2L), eq(session), eq("1"), any())).thenReturn(Map.of("id", 3));
            var importer = new AiPlateImportService("http://127.0.0.1:" + server.getAddress().getPort(),
                    "1", "", scopes, logs, json);
            assertEquals(3, importer.importResult(1, new AiPlateImport(2L, "ENTRY", session)).get("id"));
            verify(logs).receive(eq(1L), argThat(input -> "SUCCESS".equals(input.status())));
            verify(logs).attachCrop(eq(1L), eq(2L), eq(session), eq("1"), aryEq(jpeg));
        } finally {
            server.stop(0);
        }
    }
}
