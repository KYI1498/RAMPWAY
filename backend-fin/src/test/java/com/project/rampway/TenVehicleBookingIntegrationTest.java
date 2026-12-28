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
    @Autowired com.project.rampway.vehicles.service.VehicleService bookingVehicles;
    @Autowired com.project.rampway.reservations.admin.service.AdminReservationQueries adminQueries;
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
    @Autowired com.project.rampway.reservations.service.ReservationQueryService reservationQueries;
    @Autowired com.project.rampway.reservations.service.ReservationRefundService refundService;
    @Autowired com.project.rampway.reservations.service.ReservationPaymentConfirmationService confirmation;
    @Autowired com.project.rampway.payments.admin.service.OnsitePaymentService onsitePayments;
    @MockitoBean com.project.rampway.payments.service.TossPaymentsClient customerGateway;
    @MockitoBean com.project.rampway.auth.service.AuthMailSender mailSender;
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

    @Test void userAndAdminShareOneOrderAndApprovalInBothDirections() {
        for (boolean customerFirst : List.of(true,false)) {
            var input=onsiteRequest(1,3000L);
            var cars=List.of(new OnsiteBooking.VehicleInput("CROSS"+customerFirst,model,null,0,vehicleFare,BigDecimal.valueOf(2000)));
            var booking=onsite.create(admin,"cross-"+customerFirst,new OnsiteBooking.Booking(voyage,board,exit,input.bookerName(),input.bookerPhone(),input.bookerEmail(),input.passengers(),cars,3000L));
            var guest=new SessionPrincipal(null,1L,Role.GUEST,"MANAGE",input.bookerEmail(),booking.reservationId());
            if (customerFirst) payment.start(guest,booking.reservationId(),null,null);
            var order=onsitePayments.prepare(admin,booking.reservationId());
            var userOrder=payment.start(guest,booking.reservationId(),null,null).order();
            assertEquals(order.paymentId(),userOrder.id());
            String key="cross-key-"+customerFirst;
            approveGateway(order.orderId(),key,order.amount());
            var request=new com.project.rampway.payments.dto.PaymentDtos.Confirm(key,order.orderId(),order.amount());
            if (customerFirst) confirmation.confirm(guest,order.paymentId(),request);
            else onsitePayments.confirm(admin,booking.reservationId(),key);
            assertEquals("PAID",onsitePayments.confirm(admin,booking.reservationId(),key).status());
            assertEquals(com.project.rampway.payments.dto.PaymentDtos.PaymentStatus.PAID,confirmation.confirm(guest,order.paymentId(),request).paymentStatus());
            assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsitePayments.confirm(admin,booking.reservationId(),key+"-different"));
            assertEquals(1,count("select count(*) from payments where reservation_id=?",booking.reservationId()));
            verify(customerGateway,times(1)).confirm(eq(request),anyBoolean(),anyBoolean());
        }
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void simultaneousCustomerAndAdminOrderCreationReusesOnePendingOrder() throws Exception {
        var input=onsiteRequest(1,3000L);
        var booking=onsite.create(admin,"concurrent-order",input);
        var guest=new SessionPrincipal(null,1L,Role.GUEST,"MANAGE",input.bookerEmail(),booking.reservationId());
        var start=new java.util.concurrent.CountDownLatch(1);
        try (var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var customer=executor.submit(()->{start.await();return payment.start(guest,booking.reservationId(),null,null).order().id();});
            var manager=executor.submit(()->{start.await();return onsitePayments.prepare(admin,booking.reservationId()).paymentId();});
            start.countDown();
            assertEquals(customer.get(20,java.util.concurrent.TimeUnit.SECONDS),manager.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
        assertEquals(1,count("select count(*) from payments where reservation_id=?",booking.reservationId()));
        verify(customerGateway,never()).confirm(any(),anyBoolean(),anyBoolean());
    }

    @Test
    @org.springframework.transaction.annotation.Transactional(propagation=org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void simultaneousCustomerAndAdminApprovalUsesOneProviderCall() throws Exception {
        var input=onsiteRequest(1,3000L);
        var booking=onsite.create(admin,"concurrent-payment",input);
        var guest=new SessionPrincipal(null,1L,Role.GUEST,"MANAGE",input.bookerEmail(),booking.reservationId());
        var order=onsitePayments.prepare(admin,booking.reservationId());
        approveGateway(order.orderId(),"simultaneous-key",order.amount());
        var request=new com.project.rampway.payments.dto.PaymentDtos.Confirm("simultaneous-key",order.orderId(),order.amount());
        var start=new java.util.concurrent.CountDownLatch(1);
        try (var executor=java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first=executor.submit(()->{start.await();return confirmation.confirm(guest,order.paymentId(),request).paymentStatus().name();});
            var second=executor.submit(()->{start.await();return onsitePayments.confirm(admin,booking.reservationId(),request.paymentKey()).status();});
            start.countDown();
            assertEquals("PAID",first.get(20,java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("PAID",second.get(20,java.util.concurrent.TimeUnit.SECONDS));
        }
        verify(customerGateway,times(1)).confirm(eq(request),anyBoolean(),anyBoolean());
        assertEquals(1,count("select count(*) from payments where reservation_id=? and status='PAID'",booking.reservationId()));
    }

    @Test void commonAdminHttpEndpointsConnectLookupBookingAndPayment() throws Exception {
        jdbc.update("insert into vehicles(member_id,vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg) values (?,?,'HTTPADMIN','PASSENGER_CAR',4000,1800,1500,1000)",user,model);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
            new com.project.rampway.reservations.admin.controller.AdminReservationController(adminQueries, bookingVehicles,
                    org.mockito.Mockito.mock(com.project.rampway.reservations.admin.service.FieldReservationQueries.class)),
            new com.project.rampway.reservations.admin.controller.OnsiteReservationController(onsite),
            new com.project.rampway.payments.admin.controller.OnsitePaymentController(onsitePayments)).build();
        java.security.Principal principal=()->Long.toString(admin);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/vehicle-reservations/vehicle-lookup")
            .param("boardingStopId",Long.toString(board)).principal(principal).contentType("application/json").content("{\"plateNumber\":\"HTTPADMIN\"}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        String input=json.writeValueAsString(onsiteRequest(1,3000L));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/vehicle-reservations/availability")
            .principal(principal).contentType("application/json").content(input))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk());
        var created=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/vehicle-reservations")
            .principal(principal).header("Idempotency-Key","common-http").contentType("application/json").content(input))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        long id=json.readTree(created.getResponse().getContentAsString()).path("reservationId").asLong();
        var prepared=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/vehicle-reservations/"+id+"/payments").principal(principal))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        var order=json.readTree(prepared.getResponse().getContentAsString());
        approveGateway(order.path("orderId").asString(),"common-http-key",3000L);
        var paid=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/vehicle-reservations/"+id+"/payments/confirm")
            .principal(principal).contentType("application/json").content("{\"paymentKey\":\"common-http-key\"}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        assertEquals("PAID",json.readTree(paid.getResponse().getContentAsString()).path("status").asString());
        entities.flush();
        assertEquals("CONFIRMED",jdbc.queryForObject("select status from reservations where id=?",String.class,id));
    }

    @Test void everyAdministratorCanLookupBookAndPayWithinTheirScope() {
        for (String role : List.of("ADMIN","SUPER_ADMIN","FIELD_MANAGER","VESSEL_MANAGER")) {
            long manager=member("role"+UUID.randomUUID().toString().substring(0,8),role);
            if (role.equals("FIELD_MANAGER")) jdbc.update("insert into stop_assignments(member_id,voyage_stop_id,assigned_by) values (?,?,?)",manager,board,admin);
            if (role.equals("VESSEL_MANAGER")) jdbc.update("insert into vessel_assignments(member_id,vessel_id,assigned_by) values (?,1,?)",manager,admin);
            String plate="ADMINCAR"+manager;
            jdbc.update("insert into vehicles(member_id,vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg) values (?,?,?,'PASSENGER_CAR',4000,1800,1500,1000)",user,model,plate);
            assertTrue(bookingVehicles.lookupForAdminBooking(manager,new com.project.rampway.vehicles.dto.VehicleDtos.Lookup(plate),board).matched());
            var original=onsiteRequest(1,3000L);
            var input=new OnsiteBooking.Booking(voyage,board,exit,original.bookerName(),original.bookerPhone(),original.bookerEmail(),original.passengers(),
                List.of(new OnsiteBooking.VehicleInput(plate,model,null,0,vehicleFare,BigDecimal.valueOf(2000))),3000L);
            assertEquals(3000,onsite.availability(manager,input).totalAmount());
            var booking=onsite.create(manager,"all-admin-book",input);
            assertEquals(role,jdbc.queryForObject("select fare_snapshot->>'createdByRole' from reservations where id=?",String.class,booking.reservationId()));
            var order=onsitePayments.prepare(manager,booking.reservationId());
            String key="manager-key-"+manager;

            approveGateway(order.orderId(),key,order.amount());
            assertEquals("PAID",onsitePayments.confirm(manager,booking.reservationId(),key).status());
            entities.flush();
        assertEquals("CONFIRMED",jdbc.queryForObject("select status from reservations where id=?",String.class,booking.reservationId()));
        }
    }

    @Test void outOfScopeManagersAndCustomersCannotLookupBookOrPay() {
        var booking=onsite.create(admin,"scope-owner",onsiteRequest(1,3000L));
        for (String role : List.of("USER","FIELD_MANAGER","VESSEL_MANAGER")) {
            long manager=member("deny"+UUID.randomUUID().toString().substring(0,8),role);
            if (role.equals("FIELD_MANAGER")) jdbc.update("insert into stop_assignments(member_id,voyage_stop_id,assigned_by) values (?,?,?)",manager,exit,admin);
            if (role.equals("VESSEL_MANAGER")) {
                jdbc.update("insert into vessels(id,vessel_code,name,vessel_type,length_mm,width_mm,max_passengers,max_vehicles,max_vehicle_weight_kg,max_total_load_kg,status) values (2,'OTHER','Other ferry','CAR_FERRY',56470,13500,100,30,50000,200000,'ACTIVE')");
                jdbc.update("insert into vessel_assignments(member_id,vessel_id,assigned_by) values (?,2,?)",manager,admin);
            }
            assertThrows(RuntimeException.class,()->bookingVehicles.lookupForAdminBooking(manager,new com.project.rampway.vehicles.dto.VehicleDtos.Lookup("ADMINCAR"),board));
            assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsite.availability(manager,onsiteRequest(1,3000L)));
            assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsite.create(manager,"outside",onsiteRequest(1,3000L)));
            assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsitePayments.prepare(manager,booking.reservationId()));
        }
        verify(customerGateway,never()).confirm(any(),anyBoolean(),anyBoolean());
    }

    @Test void endedAssignmentBlocksApprovalAndBookingReplay() {
        var input=onsiteRequest(1,3000L);
        var booking=onsite.create(admin,"revoke-assignment",input);
        onsitePayments.prepare(admin,booking.reservationId());
        jdbc.update("update stop_assignments set ended_at=now() where member_id=? and voyage_stop_id=?",admin,board);
        assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsite.create(admin,"revoke-assignment",input));
        assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsitePayments.confirm(admin,booking.reservationId(),"revoked-key"));
        verify(customerGateway,never()).confirm(any(),anyBoolean(),anyBoolean());
        assertEquals("PENDING",jdbc.queryForObject("select status from reservations where id=?",String.class,booking.reservationId()));
    }

    @Test void assignmentRevokedDuringProviderLookupCannotFinalizePayment() {
        var booking=onsite.create(admin,"provider-revoke",onsiteRequest(1,3000L));
        var order=onsitePayments.prepare(admin,booking.reservationId());
        when(customerGateway.confirm(any(),anyBoolean(),anyBoolean())).thenAnswer(call->{
            jdbc.update("update stop_assignments set ended_at=now() where member_id=? and voyage_stop_id=?",admin,board);
            return new com.project.rampway.payments.service.TossPaymentsClient.Result(new com.project.rampway.payments.service.TossPaymentsClient.Receipt("provider-revoke-key",order.orderId(),order.amount(),"KRW","DONE",java.time.OffsetDateTime.now(),"CARD"),null);
        });
        assertThrows(com.project.rampway.common.exception.AdminRequestException.class,()->onsitePayments.confirm(admin,booking.reservationId(),"provider-revoke-key"));
        assertEquals("PENDING",jdbc.queryForObject("select status from reservations where id=?",String.class,booking.reservationId()));
    }

    // Real HTTP JSON routing and DB; authentication scope is tested separately, actor supplied by this fixture.
    @Test void httpReservationOrderAndApprovalReturnExpectedJsonAndConfirmBooking() throws Exception {
        var resolver = new org.springframework.web.method.support.HandlerMethodArgumentResolver() {
            public boolean supportsParameter(org.springframework.core.MethodParameter parameter) {
                return parameter.getParameterType() == SessionPrincipal.class;
            }
            public Object resolveArgument(org.springframework.core.MethodParameter parameter,
                    org.springframework.web.method.support.ModelAndViewContainer container,
                    org.springframework.web.context.request.NativeWebRequest request,
                    org.springframework.web.bind.support.WebDataBinderFactory factory) { return actor; }
        };
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
            new com.project.rampway.reservations.controller.ReservationRestController(creation, reservationQueries, cancellation, payment, schedules),
            new com.project.rampway.payments.controller.PaymentRestController(confirmation, payment, refundService))
            .setCustomArgumentResolvers(resolver).build();
        var createdResponse = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/reservations")
            .contentType("application/json").content(json.writeValueAsString(online(11))))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        var booking = json.readTree(createdResponse.getResponse().getContentAsString());
        assertEquals("PENDING", booking.path("reservationStatus").asString());
        var orderedResponse = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .post("/api/reservations/"+booking.path("id").asLong()+"/payments")
            .header("Idempotency-Key", "http-eleven-pay").contentType("application/json").content("{\"paymentMethod\":\"CARD\"}"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated()).andReturn();
        var order = json.readTree(orderedResponse.getResponse().getContentAsString());
        assertEquals(33000, order.path("amount").asLong());
        var request = new com.project.rampway.payments.dto.PaymentDtos.Confirm("http-payment-key", order.path("orderId").asString(),33000L);
        when(customerGateway.confirm(eq(request), anyBoolean(), anyBoolean())).thenReturn(
            new com.project.rampway.payments.service.TossPaymentsClient.Result(
                new com.project.rampway.payments.service.TossPaymentsClient.Receipt(request.paymentKey(),request.orderId(),33000L,
                    "KRW","DONE",java.time.OffsetDateTime.now(),"CARD"),null));
        var paid = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .post("/api/payments/"+order.path("id").asLong()+"/confirm")
            .contentType("application/json").content(json.writeValueAsString(request)))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk()).andReturn();
        assertEquals("PAID", json.readTree(paid.getResponse().getContentAsString()).path("paymentStatus").asString());
        entities.flush();
        entities.flush();
        assertEquals("CONFIRMED",jdbc.queryForObject("select status from reservations where id=?",String.class,booking.path("id").asLong()));
    }

    @Test void elevenVehicleBookingPaymentApprovalConfirmsAllVehiclesAndReplaysOnce() {
        var booking = creation.create(actor, online(11));
        entities.flush(); entities.clear();
        var order = payment.start(actor, booking.id(), new com.project.rampway.payments.dto.PaymentDtos.Start("CARD"), "eleven-pay").order();
        assertEquals(33000, order.amount());
        var request = new com.project.rampway.payments.dto.PaymentDtos.Confirm("customer-test-key", order.orderId(), order.amount());
        when(customerGateway.confirm(eq(request), anyBoolean(), anyBoolean())).thenReturn(
            new com.project.rampway.payments.service.TossPaymentsClient.Result(
                new com.project.rampway.payments.service.TossPaymentsClient.Receipt(request.paymentKey(), order.orderId(), order.amount(),
                    "KRW", "DONE", java.time.OffsetDateTime.now(), "CARD"), null));
        assertEquals(com.project.rampway.payments.dto.PaymentDtos.PaymentStatus.PAID, confirmation.confirm(actor, order.id(), request).paymentStatus());
        assertEquals(com.project.rampway.payments.dto.PaymentDtos.PaymentStatus.PAID, confirmation.confirm(actor, order.id(), request).paymentStatus());
        entities.flush();
        assertEquals("CONFIRMED", jdbc.queryForObject("select status from reservations where id = ?", String.class, booking.id()));
        assertEquals(11, count("select count(*) from reservation_vehicles where reservation_id = ? and status = 'RESERVED'", booking.id()));
        verify(customerGateway, times(1)).confirm(eq(request), anyBoolean(), anyBoolean());
    }

    @Test void paymentAmountTamperingIsRejectedBeforeProviderCall() {
        var booking = creation.create(actor, online(2)); entities.flush(); entities.clear();
        var order = payment.start(actor, booking.id(), new com.project.rampway.payments.dto.PaymentDtos.Start("CARD"), "bad-amount").order();
        assertThrows(ApiException.class, () -> confirmation.confirm(actor, order.id(),
            new com.project.rampway.payments.dto.PaymentDtos.Confirm("bad-amount-key", order.orderId(), 1L)));
        verify(customerGateway, never()).confirm(any(), anyBoolean(), anyBoolean());
        assertEquals("PENDING", jdbc.queryForObject("select status from reservations where id = ?", String.class, booking.id()));
    }

    @Test void onsiteElevenVehiclePaymentConfirmsReservationAndReplaysOnce() {
        var booking = onsite.create(admin, "onsite-payment-booking", onsiteRequest(11, 33000L));
        var order = onsitePayments.prepare(admin, booking.reservationId());
        assertEquals(33000, order.amount());

        approveGateway(order.orderId(), "field-test-key", order.amount());
        assertEquals("PAID", onsitePayments.confirm(admin, booking.reservationId(), "field-test-key").status());
        assertEquals("PAID", onsitePayments.confirm(admin, booking.reservationId(), "field-test-key").status());
        assertEquals("CONFIRMED", jdbc.queryForObject("select status from reservations where id = ?", String.class, booking.reservationId()));
        assertEquals(11, count("select count(*) from reservation_vehicles where reservation_id = ?", booking.reservationId()));
        verify(customerGateway, times(1)).confirm(any(), anyBoolean(), anyBoolean());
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
            jdbc.update("delete from refunds where payment_id in (select id from payments where reservation_id in (select id from reservations where voyage_id in (select id from voyages where vessel_id=1)))");
            jdbc.update("delete from payments where reservation_id in (select id from reservations where voyage_id in (select id from voyages where vessel_id=1))");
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

    private void approveGateway(String order, String key, long amount) {
        when(customerGateway.confirm(eq(new com.project.rampway.payments.dto.PaymentDtos.Confirm(key,order,amount)),anyBoolean(),anyBoolean()))
            .thenReturn(new com.project.rampway.payments.service.TossPaymentsClient.Result(
                new com.project.rampway.payments.service.TossPaymentsClient.Receipt(key,order,amount,"KRW","DONE",java.time.OffsetDateTime.now(),"CARD"),null));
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


/** FINAL SQL 전체 복원본의 고객 API 검증. DB·인증·실제 v74 배치는 사용하고 토스 응답만 대체한다. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RAMPWAY_BOOKING_DEMO_DB", matches = "true")
@Transactional
class PublicBookingDemoIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @org.springframework.test.context.bean.override.mockito.MockitoSpyBean PlacementEngineClient realEngine;
    @Autowired org.springframework.web.context.WebApplicationContext context;
    @Autowired com.project.rampway.security.JwtTokens tokens;
    @Autowired jakarta.persistence.EntityManager entities;
    @Autowired com.project.rampway.auth.repository.RefreshSessionRepository sessions;
    @MockitoBean com.project.rampway.payments.service.TossPaymentsClient gateway;
    @MockitoBean com.project.rampway.auth.service.AuthMailSender mail;
    // 원본 복원 데이터에 예약 만료/자동 배치 작업을 실행하지 않는다.
    @MockitoBean com.project.rampway.boarding.service.BoardingCallScheduler boardingScheduler;
    @MockitoBean com.project.rampway.placement.service.InitialPlacementScheduler placementScheduler;
    @MockitoBean com.project.rampway.reservations.service.PaymentReconciliationScheduler paymentScheduler;
    org.springframework.test.web.servlet.MockMvc mvc;
    String bearer;

    @BeforeEach void connectRestoredDemo() {
        assertTrue(jdbc.queryForObject("select current_database()",String.class).matches("rampway_codex_it_[0-9_]+"));
        String tag="demo"+UUID.randomUUID().toString().substring(0,8);
        long member=jdbc.queryForObject("insert into members(login_id,password_hash,name,email,phone_number,role,status) values (?,'test','Demo API Tester',?,'01000000000','USER','ACTIVE') returning id",Long.class,tag,tag+"@example.invalid");
        var now=java.time.Instant.now();
        var session=sessions.saveAndFlush(new com.project.rampway.auth.entity.RefreshSession(member,tokens.digest("refresh",tag),now,now.plusSeconds(3600)));
        bearer="Bearer "+tokens.issue("access",Long.toString(member),session.getId(),now,now.plusSeconds(3600));
        mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(context)
            .addFilters(context.getBean("springSecurityFilterChain",jakarta.servlet.Filter.class)).build();
    }

    private tools.jackson.databind.JsonNode get(String path) throws Exception {
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)
            .header("Authorization",bearer)).andReturn().getResponse();
        assertEquals(200,response.getStatus(),response.getContentAsString());
        // 실제 브라우저의 다음 HTTP 요청처럼 영속성 컨텍스트를 비운다. 데이터는 테스트 종료 시 롤백한다.
        entities.flush();entities.clear();
        return json.readTree(response.getContentAsString());
    }
    private tools.jackson.databind.JsonNode post(String path,Object body,int status) throws Exception {
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
            .header("Authorization",bearer).contentType("application/json").content(json.writeValueAsString(body)))
            .andReturn().getResponse();
        assertEquals(status,response.getStatus(),response.getContentAsString());
        // 실제 브라우저의 다음 HTTP 요청처럼 영속성 컨텍스트를 비운다. 데이터는 테스트 종료 시 롤백한다.
        entities.flush();entities.clear();
        return json.readTree(response.getContentAsString());
    }
    @Test void oneVehicleUsesRealPlacementAndPublicPaymentApis() throws Exception { bookAndPay(1); }
    @Test void twoVehiclesUseRealBatchPlacementAndOnePayment() throws Exception { bookAndPay(2); }

    private void bookAndPay(int count) throws Exception {
        var trips=get("/api/voyages?departurePortId=1&arrivalPortId=2&date=2026-12-29");
        long demo=jdbc.queryForObject("select id from voyages where voyage_number='DEMO-BOOKING-20261229-IC-JW'",Long.class);
        tools.jackson.databind.JsonNode trip=null;
        for(var row:trips.path("content")) if(row.path("id").asLong()==demo) trip=row;
        assertNotNull(trip,"Restored demo must be visible in customer search");
        var leg=java.util.Map.of("voyageId",demo,"boardingStopId",trip.path("boardingStopId").asLong(),"alightingStopId",trip.path("alightingStopId").asLong());
        var lookup=post("/api/booking/vehicle-lookup",java.util.Map.of("plateNumber","DEMO20261229"),200);
        assertTrue(lookup.path("matched").asBoolean());assertEquals(18,lookup.path("vehicleModelId").asLong());
        var quote=post("/api/reservations/quote",java.util.Map.of("trips",List.of(leg),"passengerTypes",java.util.Collections.nCopies(count,0),
            "vehicles",java.util.Collections.nCopies(count,java.util.Map.of("vehicleModelId",18,"rate",0))),200);
        var cars=new ArrayList<java.util.Map<String,Object>>();
        var people=new ArrayList<java.util.Map<String,Object>>();
        for(int i=0;i<count;i++) {
            cars.add(java.util.Map.of("plateNumber",i==0?"DEMO20261229":"DEMOSECOND","vehicleModelId",18,"driverPassengerIndex",i,"rate",0));
            people.add(java.util.Map.of("name","Demo Passenger "+i,"birthDate","1990-01-01","passengerType",0));
        }
        tools.jackson.databind.JsonNode preview;
        if(count==1) {
            var capacity=new java.util.HashMap<String,Object>(leg);capacity.put("passengers",count);capacity.put("vehicles",1);
            capacity.put("vehicleModelId",18);capacity.put("plateNumber","DEMO20261229");
            var available=post("/api/reservations/availability",capacity,200);
            assertTrue(available.path("available").asBoolean(),available.toString());
            var input=new java.util.HashMap<String,Object>(capacity);input.remove("vehicles");input.put("kind","BOOKING");
            input.put("inputFingerprint",available.path("previewContext").path("inputFingerprint").asString());
            preview=post("/api/reservations/placement-preview",input,200);
        } else preview=post("/api/reservations/placement-preview/batch",java.util.Map.of("leg",leg,"passengers",count,"vehicles",cars),200);
        assertTrue(preview.path("available").asBoolean(),preview.toString());
        var created=post("/api/reservations",java.util.Map.of("leg",leg,"booker",java.util.Map.of("name","Demo API Tester","phoneNumber","01000000000"),
            "passengers",people,"vehicles",cars,"previewId",preview.path("previewId").asString()),201);
        long id=created.path("id").asLong();assertTrue(id>0,created.toString());
        assertEquals(quote.path("total").asLong(),created.path("totalAmount").asLong());
        var order=post("/api/reservations/"+id+"/payments",java.util.Map.of("paymentMethod","CARD"),201);
        long amount=order.path("amount").asLong();String orderId=order.path("orderId").asString();
        var request=new com.project.rampway.payments.dto.PaymentDtos.Confirm("mock-demo-key",orderId,amount);
        when(gateway.confirm(eq(request),anyBoolean(),anyBoolean())).thenReturn(new com.project.rampway.payments.service.TossPaymentsClient.Result(
            new com.project.rampway.payments.service.TossPaymentsClient.Receipt(request.paymentKey(),orderId,amount,"KRW","DONE",java.time.OffsetDateTime.now(),"CARD"),null));
        var approved=post("/api/payments/"+order.path("id").asLong()+"/confirm",request,200);
        assertEquals("PAID",approved.path("paymentStatus").asString());
        assertEquals("PAID",post("/api/payments/"+order.path("id").asLong()+"/confirm",request,200).path("paymentStatus").asString());
        assertEquals("CONFIRMED",get("/api/reservations/"+id).path("reservationStatus").asString());
        entities.flush();
        assertEquals(count,jdbc.queryForObject("select count(*) from reservation_vehicles where reservation_id=?",Integer.class,id));
        assertEquals(1,jdbc.queryForObject("select count(*) from payments where reservation_id=? and status='PAID'",Integer.class,id));
        verify(gateway,times(1)).confirm(eq(request),anyBoolean(),anyBoolean());
        verify(realEngine,atLeastOnce()).request(eq("recommend"),any());
        if(count>1) verify(realEngine,atLeastOnce()).request(eq("validate"),any());
    }

    @Test void realModelsWithoutMaximumWeightRemainBlocked() throws Exception {
        long demo=jdbc.queryForObject("select id from voyages where voyage_number='DEMO-BOOKING-20261229-IC-JW'",Long.class);
        long board=jdbc.queryForObject("select id from voyage_stops where voyage_id=? and stop_order=1",Long.class,demo);
        long exit=jdbc.queryForObject("select id from voyage_stops where voyage_id=? and stop_order=2",Long.class,demo);
        assertEquals(13,jdbc.queryForObject("select count(*) from vehicle_models where id between 1 and 13 and max_weight_kg is null",Integer.class));
        var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/reservations/availability")
            .header("Authorization",bearer).contentType("application/json").content(json.writeValueAsString(java.util.Map.of("voyageId",demo,
                "boardingStopId",board,"alightingStopId",exit,"passengers",1,"vehicles",1,"vehicleModelId",1,"plateNumber","UNAPPROVED"))))
            .andReturn().getResponse();
        assertTrue(response.getStatus()>=400,response.getContentAsString());
        verifyNoInteractions(gateway);
    }
}
