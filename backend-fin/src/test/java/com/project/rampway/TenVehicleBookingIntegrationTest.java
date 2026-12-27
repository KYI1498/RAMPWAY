package com.project.rampway;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.placement.admin.service.PlacementEngineClient;
import com.project.rampway.placement.admin.service.PlacementService;
import com.project.rampway.reservations.admin.dto.OnsiteBooking;
import com.project.rampway.reservations.admin.service.OnsiteReservationService;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.service.BatchVehicleBookingService;
import com.project.rampway.reservations.service.ReservationCreationService;
import com.project.rampway.reservations.service.ReservationPaymentService;
import com.project.rampway.reservations.service.ReservationCancellationService;
import com.project.rampway.reservations.service.ReservationScheduleChangeService;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real JPA/JDBC, policies and PostgreSQL triggers; deterministic placement verdicts, no payment provider calls. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RAMPWAY_BOOKING_DB", matches = "true")
@Transactional
class TenVehicleBookingIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager entities;
    @Autowired ObjectMapper json;
    @Autowired BatchVehicleBookingService batches;
    @Autowired ReservationCreationService creation;
    @Autowired com.project.rampway.reservations.service.ReservationSpacePolicy spacePolicy;
    @Autowired OnsiteReservationService onsite;
    @Autowired ReservationPaymentService payment;
    @Autowired ReservationCancellationService cancellation;
    @Autowired ReservationScheduleChangeService schedules;
    @Autowired com.project.rampway.reservations.service.ReservationVehicleChangeService replacements;
    @Autowired com.project.rampway.reservations.service.CustomerPlacementPreviewService singlePreviews;
    @MockitoBean PlacementService placement;
    @MockitoBean PlacementEngineClient engine;
    long user, admin, fromPort, toPort, voyage, board, exit, model, passengerFare, vehicleFare;
    SessionPrincipal actor;
    boolean ownsVessel;

    @BeforeEach
    void fixture() {
        assertTrue(jdbc.queryForObject("select current_database()", String.class).matches("rampway_codex_it_[0-9_]+"));
        String tag = UUID.randomUUID().toString().substring(0, 8);
        user = member("u" + tag, "USER"); admin = member("a" + tag, "FIELD_MANAGER");
        actor = new SessionPrincipal(user, 1L, Role.USER, null, null, null);
        fromPort = jdbc.queryForObject("insert into ports(port_code,name) values (?, 'Start') returning id", Long.class, "A" + tag);
        toPort = jdbc.queryForObject("insert into ports(port_code,name) values (?, 'End') returning id", Long.class, "B" + tag);
        jdbc.update("""
            insert into vessels(id,vessel_code,name,vessel_type,length_mm,width_mm,max_passengers,max_vehicles,
                max_vehicle_weight_kg,max_total_load_kg,status)
            values (1, 'TEN-TEST', 'Test ferry','CAR_FERRY',56470,13500,100,30,50000,200000,'ACTIVE')
            """);
        ownsVessel = true;
        model = newModel("Test car", "PASSENGER_CAR", 2000);
        passengerFare = jdbc.queryForObject("insert into fares(departure_port_id,arrival_port_id,fare_type,category,amount) values (?,?,'PASSENGER','ADULT',1000) returning id", Long.class, fromPort, toPort);
        vehicleFare = jdbc.queryForObject("insert into fares(departure_port_id,arrival_port_id,fare_type,category,amount) values (?,?,'VEHICLE','PASSENGER_CAR',2000) returning id", Long.class, fromPort, toPort);
        long[] route = route(); voyage = route[0]; board = route[1]; exit = route[2];
        when(placement.previewSnapshot(anyLong(), anyLong())).thenAnswer(call -> {
            ObjectNode input = json.createObjectNode().put("vesselId", 1).put("voyageId", (Long) call.getArgument(0))
                    .put("voyageStopId", (Long) call.getArgument(1)).put("currentStopOrder", 1);
            input.putArray("vehicles"); return input;
        });
        when(engine.request(eq("recommend"), any())).thenAnswer(call -> {
            tools.jackson.databind.JsonNode input = call.getArgument(1);
            var result = json.createObjectNode(); var placements = result.putArray("candidates").addObject().putArray("placements");
            if (input.has("batchVehicleIds")) {
                for (var id : input.path("batchVehicleIds")) placements.addObject().put("reservationVehicleId", id.asLong());
            } else for (var vehicle : input.path("vehicles")) placements.addObject().put("reservationVehicleId", vehicle.path("id").asLong());
            return result;
        });
        when(engine.request(eq("validate"), any())).thenReturn(json.createObjectNode().put("valid", true));
    }

    @Test void onlineTenStoresModelsPoolsAndCombinedFareAndCancelsAllVehicles() {
        var request = online(10);
        var created = creation.create(actor, request);
        assertEquals(30000, created.totalAmount());
        assertEquals(10, count("select count(*) from reservation_vehicles where reservation_id = ? and vehicle_model_id = " + model + " and allocated_space_pool = 'GENERAL'", created.id()));
        assertEquals(10, count("select jsonb_array_length(fare_snapshot->'vehicles') from reservations where id = ?", created.id()));
        entities.flush(); entities.clear();
        var order = payment.start(actor, created.id(), new com.project.rampway.payments.dto.PaymentDtos.Start("CARD"), "ten-payment");
        assertEquals(30000, order.order().amount());
        cancellation.cancel(actor, created.id(), new ReservationDtos.Cancel("test"));
        entities.flush();
        assertEquals(10, count("select count(*) from reservation_vehicles where reservation_id = ? and status = 'CANCELLED'", created.id()));
    }

    @Test void whitelistQualificationIsRecordedForEachVehicle() {
        for (int i = 0; i < 2; i++) jdbc.update("""
            insert into vehicles(vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg,
                whitelist_enabled,whitelist_type,whitelist_organization,whitelist_valid_until,expected_loaded_weight_kg)
            values (?,?,'PASSENGER_CAR',4000,1800,1500,1000,true,'POSTAL','Fixture',current_date + 10,2000)
            """, model, "TEN" + i);
        var created = creation.create(actor, online(2));
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ? and allocated_space_pool = 'WHITELIST' and whitelist_verified_at is not null and whitelist_vehicle_id is not null", created.id()));
    }

    @Test void repositoryResidentQualificationAndAreaSummariesPreserveTheSpacePolicy() {
        jdbc.update("""
            update members set island_resident_verification = jsonb_build_object('verifiedAt', now() - interval '1 day',
                'verifiedBy', cast(? as bigint), 'portId', cast(? as bigint), 'validUntil', current_date + 10) where id = ?
            """, admin, fromPort, user);
        var created = creation.create(actor, online(2));
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ? and allocated_space_pool = 'ISLAND_RESIDENT'", created.id()));
        assertTrue(jdbc.queryForObject("select resident_verified_at is not null from reservations where id = ?", Boolean.class, created.id()));
        var summary = spacePolicy.areaSummary(board);
        assertEquals(477240000, summary.usableAreaMm2());
        assertEquals(2, summary.pools().stream().filter(pool -> "ISLAND_RESIDENT".equals(pool.pool())).findFirst().orElseThrow().reservedCount());
        var whitelist = spacePolicy.whitelistSpaceStatus(voyage, board);
        assertTrue(whitelist.hasOutboundSegment());
        assertEquals(47724000, whitelist.allocatedAreaMm2());
    }

    @Test void jpaPreviewConsumptionIsVisibleAndCannotBeReused() {
        var request = online(2);
        var prepared = batches.prepare(actor, leg(), 2, request.vehicles());
        creation.create(actor, request);
        assertTrue(jdbc.queryForObject("select jsonb_exists(validation_result,'consumedAt') from placement_plans where input_snapshot->>'previewId' = ?", Boolean.class, request.previewId()));
        assertEquals("VEHICLE_PREVIEW_INVALID", assertThrows(ApiException.class, () -> batches.consume(request.previewId(), prepared)).getCode());
    }

    @Test void aConfirmedBatchMovesAllVehiclesToTheNewVoyage() {
        var created = creation.create(actor, online(2));
        confirmFixture(created.id(), created.totalAmount());
        var route = route();
        var destination = new ReservationDtos.LegSelection(route[0], route[1], route[2]);
        var preview = schedules.previewVehicleSchedule(actor, created.id(), destination);
        assertNotNull(preview.batchPreviewId());
        var result = schedules.requestPricedMove(actor, created.id(), UUID.randomUUID(), destination, preview.batchPreviewId());
        assertEquals("APPLIED", result.status());
        entities.flush();
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ? and voyage_id = " + route[0], created.id()));
    }

    @Test void replacingOneVehiclePreservesTheOtherVehicleAndItsFare() {
        var created = creation.create(actor, online(2));
        confirmFixture(created.id(), created.totalAmount());
        var ids = jdbc.queryForList("select id from reservation_vehicles where reservation_id = ? order by id", Long.class, created.id());
        var request = new com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeInput(model, "REPLACED", null, ids.get(1));
        var preview = replacements.prepare(actor, created.id(), request);
        var verdict = singlePreviews.preview(actor, new com.project.rampway.reservations.dto.ReservationDtos.PlacementPreviewRequest(
                voyage, board, exit, model, 0, "REPLACED", null, "REPLACEMENT", created.id(), preview.requestId(), preview.inputFingerprint()));
        replacements.confirm(actor, created.id(), new com.project.rampway.reservations.dto.ReservationChangeDtos.VehicleChangeConfirm(preview.requestId(), verdict.previewId()));
        entities.flush();
        assertEquals("TEN0", jdbc.queryForObject("select plate_number from reservation_vehicles where id = ?", String.class, ids.get(0)));
        assertEquals("REPLACED", jdbc.queryForObject("select plate_number from reservation_vehicles where id = ?", String.class, ids.get(1)));
        assertEquals(6000, count("select total_amount from reservations where id = ?", created.id()));
    }

    @Test void onlineAndOnsiteCreateElevenAndMissingWeightIsStillRejected() {
        var onlineCreated = creation.create(actor, online(11));
        assertEquals(11, count("select count(*) from reservation_vehicles where reservation_id = ?", onlineCreated.id()));
        var field = onsite.create(admin, "eleven-field", onsiteRequest(11, 33000L));
        assertEquals(11, count("select count(*) from reservation_vehicles where reservation_id = ?", field.reservationId()));
        jdbc.update("update vehicle_models set max_weight_kg = null where id = ?", model);
        assertThrows(ApiException.class, () -> batches.prepare(actor, leg(), 1, inputs(1)));
    }

    @Test void elevenIsAllowedButDuplicateDriversOrPlatesAreRejected() {
        var inputs = inputs(11);
        assertEquals(11, batches.prepare(actor, leg(), 11, inputs).vehicles().size());
        var duplicate = new ArrayList<>(inputs(2)); duplicate.set(1, duplicate.getFirst());
        assertThrows(ApiException.class, () -> batches.prepare(actor, leg(), 2, duplicate));
        duplicate.set(1, new ReservationDtos.VehicleInput("OTHER", model, null, 0, 0));
        assertThrows(ApiException.class, () -> batches.prepare(actor, leg(), 2, duplicate));
        assertEquals(0, jdbc.queryForObject("select count(*) from reservations", Integer.class));
    }

    @Test void aggregateSpaceStillLimitsVehiclesButFixedGroupCapsAreRemoved() {
        jdbc.update("update voyages set vehicle_space_policy_snapshot = '{\"whitelistPercent\":10,\"islandResidentPercent\":20,\"decks\":[{\"usableVehicleAreaMm2\":20000000}]}'::jsonb where id = ?", voyage);
        assertThrows(ApiException.class, () -> batches.prepare(actor, leg(), 2, inputs(2)));
        jdbc.update("update voyages set vehicle_space_policy_snapshot = '{\"whitelistPercent\":10,\"islandResidentPercent\":20,\"decks\":[{\"usableVehicleAreaMm2\":477240000}]}'::jsonb where id = ?", voyage);
        long large = newModel("Test bus", "BUS", 6000);
        var inputs = List.of(new ReservationDtos.VehicleInput("BUS1", large, null, 0, 0),
                new ReservationDtos.VehicleInput("BUS2", large, null, 1, 0), new ReservationDtos.VehicleInput("BUS3", large, null, 2, 0));
        assertEquals(3, batches.prepare(actor, leg(), 3, inputs).vehicles().size());
    }

    @Test void totalVehicleWeightIsCheckedForTheWholeBatch() {
        long heavyVan = newModel("Heavy van", "VAN", 20000);
        var cars = java.util.stream.IntStream.range(0, 10).mapToObj(i -> new ReservationDtos.VehicleInput("HEAVY" + i, heavyVan, null, i, 0)).toList();
        assertThrows(ApiException.class, () -> batches.prepare(actor, leg(), 10, cars));
        verify(engine, never()).request(anyString(), any());
    }

    @Test void roundTripStoresBothVehicleListsUnderOnePaymentRoot() {
        var outbound = online(2);
        var returning = route();
        jdbc.update("update voyages set scheduled_departure_at = scheduled_departure_at + interval '2 days', scheduled_arrival_at = scheduled_arrival_at + interval '2 days' where id = ?", returning[0]);
        jdbc.update("update voyage_stops set port_id = ?, scheduled_departure_at = scheduled_departure_at + interval '2 days' where id = ?", toPort, returning[1]);
        jdbc.update("update voyage_stops set port_id = ?, scheduled_arrival_at = scheduled_arrival_at + interval '2 days' where id = ?", fromPort, returning[2]);
        jdbc.update("insert into fares(departure_port_id,arrival_port_id,fare_type,category,amount) values (?,?,'PASSENGER','ADULT',1000),(?,?,'VEHICLE','PASSENGER_CAR',2000)", toPort, fromPort, toPort, fromPort);
        var leg = new ReservationDtos.LegSelection(returning[0],returning[1],returning[2]);
        var preview = batches.preview(actor, new ReservationDtos.BatchPlacementPreviewRequest(leg, 2, inputs(2)));
        var inbound = new ReservationDtos.Create(leg, outbound.booker(), outbound.passengers(), outbound.vehicles(), preview.previewId());
        var result = creation.createRoundTrip(actor, new ReservationDtos.RoundTripRequest(outbound, inbound));
        assertEquals(12000, result.totalAmount());
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ?", result.outbound().id()));
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ?", result.inbound().id()));
        assertEquals(result.outbound().id(), jdbc.queryForObject("select round_trip_root_id from reservations where id = ?", Long.class, result.inbound().id()));
    }

    @Test void changedInputCannotConsumeTheBatchVerdictAndAnIncompletePlanIsRejected() {
        var request = online(2);
        var changed = new ArrayList<>(request.vehicles());
        changed.set(1, new ReservationDtos.VehicleInput("CHANGED", model, null, 1, 0));
        var prepared = batches.prepare(actor, leg(), 2, changed);
        assertThrows(ApiException.class, () -> batches.consume(request.previewId(), prepared));
        when(engine.request(eq("recommend"), any())).thenReturn(json.createObjectNode().set("candidates", json.createArrayNode()));
        assertThrows(ApiException.class, () -> batches.preview(actor, new ReservationDtos.BatchPlacementPreviewRequest(leg(), 2, inputs(2))));
    }

    @Test void twoVehicleOnlineAndOnsiteBookingsKeepBothDriversAndCombinedFares() {
        var onlineCreated = creation.create(actor, online(2));
        var onsiteRequest = onsiteRequest(2, 6000L);
        assertEquals(6000, onsite.availability(admin, onsiteRequest).totalAmount());
        var onsiteCreated = onsite.create(admin, "onsite-two", onsiteRequest);
        assertEquals(6000, onlineCreated.totalAmount());
        assertEquals(6000, onsiteCreated.amount());
        for (long id : new long[]{onlineCreated.id(), onsiteCreated.reservationId()}) {
            assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ?", id));
            assertEquals(2, count("select count(distinct driver_passenger_id) from reservation_vehicles where reservation_id = ?", id));
        }
    }

    @Test void onsiteAllowsElevenAndRejectsChangedQuoteWithoutSaving() {
        long before = jdbc.queryForObject("select count(*) from reservations where voyage_id = ?", Long.class, voyage);
        assertEquals(33000, onsite.availability(admin, onsiteRequest(11, 33000L)).totalAmount());
        var failure = assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                () -> onsite.create(admin, "wrong-quote", onsiteRequest(2, 1L)));
        assertEquals("FARE_CHANGED", failure.code());
        assertEquals(before, jdbc.queryForObject("select count(*) from reservations where voyage_id = ?", Long.class, voyage));
    }

    @Test void onsiteTenWorksAfterOnlineCutoffAndReplaysWithoutDuplicatingVehicles() {
        jdbc.update("update voyages set online_booking_closes_at = now() - interval '1 minute' where id = ?", voyage);
        var people = java.util.stream.IntStream.range(0, 10).mapToObj(i -> new OnsiteBooking.PassengerInput("Person" + i, LocalDate.of(1990, 1, 1), "ADULT", passengerFare)).toList();
        var cars = java.util.stream.IntStream.range(0, 10).mapToObj(i -> new OnsiteBooking.VehicleInput("ONS" + i, model, null, i, vehicleFare, BigDecimal.valueOf(2000))).toList();
        var request = new OnsiteBooking.Booking(voyage, board, exit, "Booker", "01012345678", "booker@example.invalid", people, cars, 30000L);
        assertEquals(30000, onsite.availability(admin, request).totalAmount());
        var created = onsite.create(admin, "onsite-ten", request);
        assertEquals(created.reservationId(), onsite.create(admin, "onsite-ten", request).reservationId());
        var changedRequest = new OnsiteBooking.Booking(voyage, board, exit, "Changed Booker", "01012345678",
                "booker@example.invalid", people, cars, 30000L);
        var conflict = assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                () -> onsite.create(admin, "onsite-ten", changedRequest));
        assertEquals("IDEMPOTENCY_KEY_CONFLICT", conflict.code());
        assertEquals(10, count("select count(*) from reservation_vehicles where reservation_id = ? and allocated_space_pool = 'GENERAL' and vehicle_model_id = " + model, created.reservationId()));
        assertThrows(ApiException.class, () -> batches.preview(actor, new ReservationDtos.BatchPlacementPreviewRequest(leg(), 2, inputs(2))));
    }

    @Test void sqlAllowsEleventhVehicleAndMoreThanTwoLargeVehicles() {
        var created = creation.create(actor, online(10));
        long passenger = jdbc.queryForObject("insert into passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,fare_amount) values (?,?,'Extra','1990-01-01','ADULT',70,1000) returning id", Long.class, created.id(), passengerFare);
        jdbc.update("""
            insert into reservation_vehicles(reservation_id,driver_passenger_id,fare_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,weight_kg,fare_amount,voyage_id,booker_type,member_id,vehicle_model_id,allocated_space_pool)
            values (?,?,?,'ELEVEN','PASSENGER_CAR',4000,1800,1500,2000,2000,?,'MEMBER',?,?, 'GENERAL')
            """, created.id(), passenger, vehicleFare, voyage, user, model);
        long large = newModel("Test bus", "BUS", 6000);
        var ids = jdbc.queryForList("select id from reservation_vehicles where reservation_id = ? order by id", Long.class, created.id());
        jdbc.update("update reservation_vehicles set vehicle_model_id = ? where id in (?,?)", large, ids.get(0), ids.get(1));
        jdbc.update("update reservation_vehicles set vehicle_model_id = ? where id = ?", large, ids.get(2));
        assertEquals(11, count("select count(*) from reservation_vehicles where reservation_id = ?", created.id()));
    }

    @Test void sqlRejectsMissingModelsAndStaleModelSpecifications() {
        var created = creation.create(actor, online(2));
        long driver = jdbc.queryForObject("insert into passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,fare_amount) values (?,?,'Third','1990-01-01','ADULT',70,1000) returning id", Long.class, created.id(), passengerFare);
        String insert = "insert into reservation_vehicles(reservation_id,driver_passenger_id,fare_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,weight_kg,fare_amount,voyage_id,booker_type,vehicle_model_id,allocated_space_pool) values (?,?,?,'STALE','PASSENGER_CAR',4000,1800,1500,1000,2000,?,'MEMBER',?,'GENERAL')";
        failsInSavepoint(() -> jdbc.update(insert, created.id(), driver, vehicleFare, voyage, model));
        failsInSavepoint(() -> jdbc.update(insert, created.id(), driver, vehicleFare, voyage, null));
        assertEquals(2, count("select count(*) from reservation_vehicles where reservation_id = ?", created.id()));
    }

    @Test void explicitDeadlinesArePreservedAndDefaultsFollowDeparture() {
        assertTrue(jdbc.queryForObject("select online_booking_closes_at = scheduled_departure_at - interval '1 hour' from voyages where id = ?", Boolean.class, voyage));
        jdbc.update("update voyages set online_booking_closes_at = scheduled_departure_at - interval '30 minutes' where id = ?", voyage);
        assertTrue(jdbc.queryForObject("select online_booking_closes_at = scheduled_departure_at - interval '30 minutes' from voyages where id = ?", Boolean.class, voyage));
        jdbc.update("update voyages set scheduled_departure_at = scheduled_departure_at + interval '10 minutes' where id = ?", voyage);
        assertTrue(jdbc.queryForObject("select online_booking_closes_at = scheduled_departure_at - interval '40 minutes' from voyages where id = ?", Boolean.class, voyage));
        jdbc.update("update voyages set online_booking_closes_at = null where id = ?", voyage);
        jdbc.update("update voyages set scheduled_departure_at = scheduled_departure_at + interval '10 minutes' where id = ?", voyage);
        assertTrue(jdbc.queryForObject("select online_booking_closes_at = scheduled_departure_at - interval '1 hour' from voyages where id = ?", Boolean.class, voyage));
        failsInSavepoint(() -> jdbc.update("update voyages set online_booking_closes_at = scheduled_departure_at + interval '1 minute' where id = ?", voyage));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void concurrentOnlineAndOnsiteCannotBothTakeTheLastTwoPlaces() throws Exception {
        jdbc.update("update vessels set max_vehicles = 2 where id = 1");
        var online = online(2);
        var people = List.of(new OnsiteBooking.PassengerInput("One", LocalDate.of(1990,1,1), "ADULT", passengerFare),
                new OnsiteBooking.PassengerInput("Two", LocalDate.of(1990,1,1), "ADULT", passengerFare));
        var cars = List.of(new OnsiteBooking.VehicleInput("RACE1", model, null, 0, vehicleFare, BigDecimal.valueOf(2000)),
                new OnsiteBooking.VehicleInput("RACE2", model, null, 1, vehicleFare, BigDecimal.valueOf(2000)));
        var request = new OnsiteBooking.Booking(voyage, board, exit, "Booker", "01012345678", "race@example.invalid", people, cars, 6000L);
        var start = new java.util.concurrent.CountDownLatch(1);
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { start.await(); try { creation.create(actor, online); return true; } catch (RuntimeException expected) { return false; } });
            var second = executor.submit(() -> { start.await(); try { onsite.create(admin, "race", request); return true; } catch (RuntimeException expected) { return false; } });
            start.countDown();
            assertEquals(1, (first.get(20, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0) + (second.get(20, java.util.concurrent.TimeUnit.SECONDS) ? 1 : 0));
        }
        assertEquals(2, jdbc.queryForObject("select count(*) from reservation_vehicles", Integer.class));
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void failedSecondInsertRollsBackWholeBookingAndPreviewConsumption() {
        var request = online(2);
        jdbc.execute("create function public.it_fail_second_vehicle() returns trigger language plpgsql as $$ begin if NEW.plate_number = 'TEN1' then raise exception 'test failure'; end if; return NEW; end $$");
        jdbc.execute("create trigger zz_it_fail_second_vehicle before insert on reservation_vehicles for each row execute function public.it_fail_second_vehicle()");
        try {
            assertThrows(RuntimeException.class, () -> creation.create(actor, request));
            assertEquals(0, jdbc.queryForObject("select count(*) from reservations", Integer.class));
            assertEquals(0, jdbc.queryForObject("select count(*) from reservation_vehicles", Integer.class));
            assertFalse(jdbc.queryForObject("select jsonb_exists(validation_result,'consumedAt') from placement_plans where input_snapshot->>'previewId' = ?", Boolean.class, request.previewId()));
        } finally {
            jdbc.execute("drop trigger zz_it_fail_second_vehicle on reservation_vehicles");
            jdbc.execute("drop function public.it_fail_second_vehicle()");
        }
    }

    @org.junit.jupiter.api.AfterEach
    void cleanupCommittedFixture() {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive()) {
            assertTrue(jdbc.queryForObject("select current_database()", String.class).matches("rampway_codex_it_[0-9_]+"));
            if (!ownsVessel) return;
            jdbc.update("delete from placement_plans where vessel_id = 1");
            jdbc.update("delete from reservation_vehicles where voyage_id in (select id from voyages where vessel_id = 1)");
            jdbc.update("delete from passengers where reservation_id in (select id from reservations where voyage_id in (select id from voyages where vessel_id = 1))");
            jdbc.update("delete from reservations where voyage_id in (select id from voyages where vessel_id = 1)");
            jdbc.update("delete from stop_assignments where member_id = ?", admin);
            jdbc.update("delete from voyage_segments where voyage_id in (select id from voyages where vessel_id = 1)");
            jdbc.update("delete from voyage_stops where voyage_id in (select id from voyages where vessel_id = 1)");
            jdbc.update("delete from voyages where vessel_id = 1");
            jdbc.update("delete from vessels where id = 1");
            jdbc.update("delete from fares where departure_port_id = ?", fromPort);
            jdbc.update("delete from vehicle_models where id = ?", model);
            jdbc.update("delete from ports where id in (?,?)", fromPort, toPort);
            jdbc.update("delete from members where id in (?,?)", user, admin);
        }
    }

    private void confirmFixture(long id, long amount) {
        entities.flush();
        jdbc.update("update reservations set status = 'CONFIRMED', confirmed_at = now(), expires_at = null where id = ?", id);
        jdbc.update("insert into payments(reservation_id,order_number,payment_key,provider,payment_method,amount,status,paid_at) values (?,?,'fixture-key','TOSS_PAYMENTS','CARD',?,'PAID',now())", id, "PAID-" + UUID.randomUUID(), amount);
        entities.clear();
    }

    // Synthetic fixtures only: never use these weights or identities as operating data.
    private OnsiteBooking.Booking onsiteRequest(int count, Long expectedTotal) {
        var people = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> new OnsiteBooking.PassengerInput("Person" + i, LocalDate.of(1990, 1, 1), "ADULT", passengerFare)).toList();
        var cars = java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> new OnsiteBooking.VehicleInput("ONS" + i, model, null, i, vehicleFare, BigDecimal.valueOf(2000))).toList();
        return new OnsiteBooking.Booking(voyage, board, exit, "Booker", "01012345678", "booker@example.invalid", people, cars, expectedTotal);
    }

    private ReservationDtos.Create online(int count) {
        var preview = batches.preview(actor, new ReservationDtos.BatchPlacementPreviewRequest(leg(), count, inputs(count)));
        var people = java.util.stream.IntStream.range(0, count).mapToObj(i -> new ReservationDtos.PassengerInput("Person" + i, LocalDate.of(1990, 1, 1), 0)).toList();
        return new ReservationDtos.Create(leg(), new ReservationDtos.Booker("Booker", "01012345678", null), people, inputs(count), preview.previewId());
    }
    private List<ReservationDtos.VehicleInput> inputs(int count) {
        return java.util.stream.IntStream.range(0, count).mapToObj(i -> new ReservationDtos.VehicleInput("TEN" + i, model, null, i, 0)).toList();
    }
    private ReservationDtos.LegSelection leg() { return new ReservationDtos.LegSelection(voyage, board, exit); }
    private int count(String sql, long id) { return jdbc.queryForObject(sql, Integer.class, id); }
    private long member(String tag, String role) {
        return jdbc.queryForObject("insert into members(login_id,password_hash,name,email,phone_number,role,status) values (?,'test','Tester',?,'01012345678',?,'ACTIVE') returning id", Long.class, tag, tag + "@example.invalid", role);
    }
    private long newModel(String name, String kind, int weight) {
        return jdbc.queryForObject("insert into vehicle_models(manufacturer,model_name,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg,max_weight_kg,fare_class_code) values ('Fixture',?,?,4000,1800,1500,1000,?,'CAR') returning id", Long.class, name, kind, weight);
    }
    private long[] route() {
        long v = jdbc.queryForObject("""
            insert into voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,scheduled_arrival_at,vehicle_space_policy_snapshot)
            values (1,?,current_date + 3,now() + interval '3 days',now() + interval '3 days 2 hours',
            '{"whitelistPercent":10,"islandResidentPercent":20,"decks":[{"usableVehicleAreaMm2":477240000}]}') returning id
            """, Long.class, "TEN-" + UUID.randomUUID());
        long b = jdbc.queryForObject("insert into voyage_stops(voyage_id,port_id,stop_order,scheduled_departure_at,boarding_allowed,alighting_allowed,status) values (?,?,1,now()+interval '3 days',true,false,'SCHEDULED') returning id", Long.class, v, fromPort);
        long e = jdbc.queryForObject("insert into voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,boarding_allowed,alighting_allowed,status) values (?,?,2,now()+interval '3 days 2 hours',false,true,'SCHEDULED') returning id", Long.class, v, toPort);
        jdbc.update("insert into voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status) values (?,?,?,1,'OPEN')", v, b, e);
        jdbc.update("insert into stop_assignments(member_id,voyage_stop_id,assigned_by) values (?,?,?)", admin, b, admin);
        return new long[]{v,b,e};
    }
    private void failsInSavepoint(Runnable action) {
        jdbc.execute("savepoint expected_failure");
        var error = assertThrows(org.springframework.dao.DataAccessException.class, action::run);
        assertInstanceOf(java.sql.SQLException.class, error.getMostSpecificCause());
        assertEquals("23514", ((java.sql.SQLException) error.getMostSpecificCause()).getSQLState());
        jdbc.execute("rollback to savepoint expected_failure");
        jdbc.execute("release savepoint expected_failure");
    }
}
