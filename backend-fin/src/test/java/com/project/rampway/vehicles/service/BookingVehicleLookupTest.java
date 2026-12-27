package com.project.rampway.vehicles.service;

import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.entity.Vehicle;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 고객 번호판 조회가 본인 차량과 승인된 목록만 사용하는지 확인한다.
class BookingVehicleLookupTest {
    private final VehicleRepository vehicles = mock(VehicleRepository.class);
    private final VehicleModelRepository models = mock(VehicleModelRepository.class);

    // 회원은 본인 차량의 정규화된 번호판으로 모델명과 운임 분류를 조회한다.
    @Test
    void memberFindsOwnRegisteredVehicle() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var vehicle = mock(Vehicle.class);
        when(vehicle.getVehicleModelIdReference()).thenReturn(model("COMPACT"));
        when(vehicles.findFirstByMemberIdAndPlateNumberAndDeletedAtIsNullOrderByIdDesc(7L, "12가3456"))
                .thenReturn(Optional.of(vehicle));

        var result = service(List.of()).lookupForBooking(member, new VehicleDtos.Lookup("12가- 3456"));

        assertEquals(new VehicleDtos.LookupResult(true, 5L, "예제 모델", "COMPACT"), result);
        verifyNoInteractions(models);
    }

    // 예매용으로 인증한 비회원은 승인 목록만 검색하고 회원 차량은 검색하지 않는다.
    @Test
    void guestMatchesOnlyApprovedModel() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "CREATE", "guest@example.test", null);
        when(models.findById(5L)).thenReturn(Optional.of(model("COMPACT")));
        var service = service(List.of(new BookingVehicleLookupProperties.ApprovedVehicle("12가-3456", 5L)));

        assertTrue(service.lookupForBooking(guest, new VehicleDtos.Lookup("12가3456")).matched());
        assertFalse(service.lookupForBooking(guest, new VehicleDtos.Lookup("34나5678")).matched());
        verifyNoInteractions(vehicles);
    }

    // 인증 전에는 승인 목록도 조회하지 않으며, 미매칭 응답에는 세 개의 null 필드가 유지된다.
    @Test
    void anonymousLookupReturnsExplicitNullFields() {
        var service = service(List.of(new BookingVehicleLookupProperties.ApprovedVehicle("12가3456", 5L)));
        var result = service.lookupForBooking(null, new VehicleDtos.Lookup("12가3456"));
        var json = new ObjectMapper().valueToTree(result);

        assertFalse(result.matched());
        for (String field : List.of("vehicleModelId", "modelName", "fareClassCode")) {
            assertTrue(json.has(field));
            assertTrue(json.get(field).isNull());
        }
        verifyNoInteractions(models, vehicles);
    }

    // 운임 분류가 없는 모델은 예매에 바로 사용할 수 없으므로 미매칭을 반환한다.
    @Test
    void modelWithoutFareClassIsNotMatched() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "CREATE", "guest@example.test", null);
        when(models.findById(5L)).thenReturn(Optional.of(model(null)));

        assertEquals(VehicleDtos.LookupResult.unmatched(), service(List.of(
                new BookingVehicleLookupProperties.ApprovedVehicle("12가3456", 5L)))
                .lookupForBooking(guest, new VehicleDtos.Lookup("12가3456")));
    }

    @Test
    void adminFindsDatabaseVehicleEvenWithoutFareClassOrMaximumWeight() {
        var members=mock(MemberRepository.class);
        var admin=mock(com.project.rampway.members.entity.Member.class);
        when(admin.getRole()).thenReturn(Role.ADMIN);
        when(admin.getStatus()).thenReturn("ACTIVE");
        when(members.findById(7L)).thenReturn(Optional.of(admin));
        var vehicle=new Vehicle(99L,"test001",model(null),false);
        when(vehicles.findForAdminBooking(eq("TEST001"),any())).thenReturn(List.of(vehicle));
        var result=new VehicleService(vehicles,models,members,new BookingVehicleLookupProperties(List.of()), mock(com.project.rampway.members.admin.service.AdminScopeService.class))
                .lookupForAdminBooking(7L,new VehicleDtos.Lookup(" test-001 "));
        assertTrue(result.matched());assertEquals("TEST001",result.plateNumber());
        assertEquals(5L,result.vehicleModelId());assertNull(result.fareClassCode());assertNull(result.maxWeightKg());
        verifyNoInteractions(models);
    }

    @Test
    void adminLookupDoesNotUseTheConfiguredTestPlateWhenDatabaseHasNoVehicle() {
        var members=mock(MemberRepository.class);
        var admin=mock(com.project.rampway.members.entity.Member.class);
        when(admin.getRole()).thenReturn(Role.SUPER_ADMIN);when(admin.getStatus()).thenReturn("ACTIVE");
        when(members.findById(7L)).thenReturn(Optional.of(admin));
        when(vehicles.findForAdminBooking(eq("TEST001"),any())).thenReturn(List.of());
        var service=new VehicleService(vehicles,models,members,new BookingVehicleLookupProperties(List.of(
                new BookingVehicleLookupProperties.ApprovedVehicle("TEST001",1L))), mock(com.project.rampway.members.admin.service.AdminScopeService.class));
        assertFalse(service.lookupForAdminBooking(7L,
                new VehicleDtos.Lookup("test001")).matched());
        verifyNoInteractions(models);
    }

    @Test
    void adminLookupRejectsCustomerAndRevokedAdministrator() {
        var members=mock(MemberRepository.class);
        var service=new VehicleService(vehicles,models,members,new BookingVehicleLookupProperties(List.of()), mock(com.project.rampway.members.admin.service.AdminScopeService.class));
        assertThrows(com.project.rampway.common.exception.ApiException.class,()->service.lookupForAdminBooking(
                0L,new VehicleDtos.Lookup("TEST001")));
        var revoked=mock(com.project.rampway.members.entity.Member.class);
        when(revoked.getRole()).thenReturn(Role.USER);when(revoked.getStatus()).thenReturn("ACTIVE");
        when(members.findById(7L)).thenReturn(Optional.of(revoked));
        assertThrows(com.project.rampway.common.exception.ApiException.class,()->service.lookupForAdminBooking(
                7L,new VehicleDtos.Lookup("TEST001")));
        verifyNoInteractions(vehicles,models);
    }

    @Test
    void adminLookupReportsMissingModelAndDuplicatePlatesSeparately() {
        var members=mock(MemberRepository.class);
        var admin=mock(com.project.rampway.members.entity.Member.class);
        when(admin.getRole()).thenReturn(Role.ADMIN);when(admin.getStatus()).thenReturn("ACTIVE");
        when(members.findById(7L)).thenReturn(Optional.of(admin));
        var service=new VehicleService(vehicles,models,members,new BookingVehicleLookupProperties(List.of()), mock(com.project.rampway.members.admin.service.AdminScopeService.class));
        long actor=7L;
        var vehicle=mock(Vehicle.class);
        when(vehicles.findForAdminBooking(eq("TEST001"),any())).thenReturn(List.of(vehicle));
        var missing=assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                ()->service.lookupForAdminBooking(actor,new VehicleDtos.Lookup("TEST001")));
        assertEquals("VEHICLE_MODEL_NOT_LINKED",missing.code());
        when(vehicles.findForAdminBooking(eq("TEST001"),any())).thenReturn(List.of(vehicle,vehicle));
        var duplicate=assertThrows(com.project.rampway.common.exception.AdminRequestException.class,
                ()->service.lookupForAdminBooking(actor,new VehicleDtos.Lookup("TEST001")));
        assertEquals("VEHICLE_PLATE_AMBIGUOUS",duplicate.code());
    }

    @Test
    void adminControllerAcceptsTestPlateAndReturnsNoStoreResponse() throws Exception {
        var service=mock(VehicleService.class);
        long actor=7L;
        when(service.lookupForAdminBooking(eq(actor),any(),isNull())).thenReturn(new VehicleDtos.AdminBookingVehicle(
                true,9L,"TEST001",5L,"예제 모델","PASSENGER_CAR",4000,1800,1500,
                java.math.BigDecimal.valueOf(1500),null,null));
        var controller=new com.project.rampway.reservations.admin.controller.AdminReservationController(
                mock(com.project.rampway.reservations.admin.service.AdminReservationQueries.class),service);
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(controller)
                .build();
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken("7",null,List.of()));
        try {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/reservations/vehicle-lookup")
                    .principal(() -> "7").contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"plateNumber\":\"test001\"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.matched").value(true))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.vehicleModelId").value(5));
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/admin/reservations/vehicle-lookup")
                    .principal(() -> "7").contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{\"plateNumber\":\" \"}"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isBadRequest());
            verify(service,times(1)).lookupForAdminBooking(eq(actor),any(),isNull());
        } finally {
            org.springframework.security.core.context.SecurityContextHolder.clearContext();
        }
    }

    // 명시적으로 실행할 때만 기존 DB에서 JPA 쿼리와 예약 검색을 읽기 전용으로 검증한다.
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named="ADMIN_VEHICLE_DB_READONLY",matches="true")
    void databaseLookupAndReservationSearchUseNormalizedPlates() {
        var dataSource=new org.springframework.jdbc.datasource.DriverManagerDataSource(
                System.getenv("DB_URL"),System.getenv("DB_USERNAME"),System.getenv("DB_PASSWORD"));
        var factory=new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(dataSource);
        factory.setPackagesToScan("com.project.rampway");
        factory.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(java.util.Map.of("hibernate.hbm2ddl.auto","none",
                "hibernate.connection.provider_disables_autocommit","false"));
        factory.afterPropertiesSet();
        var entityManager=factory.getObject().createEntityManager();
        try {
            entityManager.getTransaction().begin();
            entityManager.createNativeQuery("SET TRANSACTION READ ONLY").executeUpdate();
            var raw=(String)entityManager.createNativeQuery(
                    "select plate_number from vehicles where deleted_at is null order by id limit 1",String.class).getSingleResult();
            var plate=VehicleService.normalizePlate(raw);
            var repositories=new org.springframework.data.jpa.repository.support.JpaRepositoryFactory(entityManager);
            var repository=repositories.getRepository(VehicleRepository.class);
            var result=repository.findForAdminBooking(plate,org.springframework.data.domain.PageRequest.of(0,2));
            assertFalse(result.isEmpty());
            for(var vehicle:result) {
                assertNull(vehicle.getDeletedAt());assertEquals(plate,VehicleService.normalizePlate(vehicle.getPlateNumber()));
            }
            var queries=new com.project.rampway.reservations.admin.service.AdminReservationQueries(
                    repositories.getRepository(com.project.rampway.reservations.repository.ReservationRepository.class),
                    repositories.getRepository(com.project.rampway.reservations.repository.PassengerRepository.class),
                    repositories.getRepository(com.project.rampway.reservations.repository.ReservationVehicleRepository.class),
                    repositories.getRepository(com.project.rampway.payments.repository.PaymentRepository.class));
            assertNotNull(queries.reservations("test-001",null,null,null,null,0,10));
            assertNotNull(queries.reservations(plate,null,null,null,null,0,10));
            var reservedPlate=(String)entityManager.createNativeQuery(
                    "select plate_number from reservation_vehicles order by id limit 1",String.class).getSingleResult();
            var bookings=queries.reservations(reservedPlate,null,null,null,null,0,10);
            assertTrue(bookings.totalElements()>0);
            var normalizedBookings=queries.reservations(" " + reservedPlate.toLowerCase(java.util.Locale.ROOT) + "- ",
                    null,null,null,null,0,10);
            assertEquals(bookings.totalElements(),normalizedBookings.totalElements());
            assertEquals(bookings.content(),normalizedBookings.content());
        } finally {
            if(entityManager.getTransaction().isActive())entityManager.getTransaction().rollback();
            entityManager.close();factory.destroy();
        }
    }

    @Test
    void bookingModelResolverChecksOwnershipAndMatchesTheSelectedPlateAndModel() {
        var member = new SessionPrincipal(7L, 1L, Role.USER, null, null, null);
        var saved = mock(Vehicle.class);
        when(saved.getPlateNumber()).thenReturn("12가3456");
        when(saved.getVehicleModelId()).thenReturn(5L);
        when(vehicles.findByIdAndMemberIdAndDeletedAtIsNull(10L, 7L)).thenReturn(Optional.of(saved));
        var model = model("COMPACT");
        when(models.findById(5L)).thenReturn(Optional.of(model));
        var service = service(List.of());
        assertSame(model, service.resolveBookingModel(member, null, "12가3456", 10L));
        assertThrows(com.project.rampway.common.exception.ApiException.class,
                () -> service.resolveBookingModel(member, 6L, "12가3456", 10L));
        assertThrows(com.project.rampway.common.exception.ApiException.class,
                () -> service.resolveBookingModel(member, 5L, "OTHER", 10L));
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "CREATE", "guest@example.invalid", null);
        assertThrows(com.project.rampway.common.exception.ApiException.class,
                () -> service.resolveBookingModel(guest, 5L, "12가3456", 10L));
    }

    @Test
    void bookingSnapshotRequiresDimensionsTypeAndAnApprovedMaximumWeight() {
        var model = model("COMPACT");
        model.setVehicleType("PASSENGER_CAR"); model.setLengthMm(4800); model.setWidthMm(1800); model.setHeightMm(1500);
        var error = assertThrows(com.project.rampway.common.exception.ApiException.class,
                () -> com.project.rampway.reservations.entity.ReservationVehicle.Specifications.forBooking(model));
        assertEquals("CAPACITY_POLICY_UNAVAILABLE", error.getCode());
        model.setMaxWeightKg(java.math.BigDecimal.valueOf(2200));
        var specs = com.project.rampway.reservations.entity.ReservationVehicle.Specifications.forBooking(model);
        assertEquals(java.math.BigDecimal.valueOf(2200), specs.weightKg());
        assertEquals(4800, specs.lengthMm());
    }

    private VehicleService service(List<BookingVehicleLookupProperties.ApprovedVehicle> approved) {
        return new VehicleService(vehicles, models, mock(MemberRepository.class),
                new BookingVehicleLookupProperties(approved), mock(com.project.rampway.members.admin.service.AdminScopeService.class));
    }

    private VehicleModel model(String fareClass) {
        var model = new VehicleModel();
        model.setId(5L);
        model.setModelName("예제 모델");
        model.setFareClassCode(fareClass);
        return model;
    }
}
