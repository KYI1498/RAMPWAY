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
        verify(vehicles).findPublicWhitelistModelIds("12가3456", false);
        verify(vehicles).findPublicWhitelistModelIds("34나5678", false);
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

    @Test
    void guestFindsPublicWhitelistModelFromDatabase() {
        var guest = new SessionPrincipal(null, 1L, Role.GUEST, "CREATE", "guest@example.test", null);
        when(vehicles.findPublicWhitelistModelIds("97에3008", true)).thenReturn(List.of(40L));
        when(models.findById(40L)).thenReturn(Optional.of(model("PASSENGER_CAR")));
        var visibility = mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class);
        when(visibility.allowEstrDemo()).thenReturn(true);
        var service = new VehicleService(vehicles, models, mock(MemberRepository.class),
                new BookingVehicleLookupProperties(List.of()),
                mock(com.project.rampway.members.admin.service.AdminScopeService.class), visibility);
        assertTrue(service.lookupForBooking(guest, new VehicleDtos.Lookup("97에3008")).matched());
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

    private VehicleService service(List<BookingVehicleLookupProperties.ApprovedVehicle> approved) {
        return new VehicleService(vehicles, models, mock(MemberRepository.class),
                new BookingVehicleLookupProperties(approved), mock(com.project.rampway.members.admin.service.AdminScopeService.class),
                mock(com.project.rampway.voyages.service.CustomerVoyageVisibility.class));
    }

    private VehicleModel model(String fareClass) {
        var model = new VehicleModel();
        model.setId(5L);
        model.setModelName("예제 모델");
        model.setFareClassCode(fareClass);
        return model;
    }
}
