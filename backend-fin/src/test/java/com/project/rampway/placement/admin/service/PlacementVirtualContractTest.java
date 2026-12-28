package com.project.rampway.placement.admin.service;

import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlacementVirtualContractTest {
    @Test
    void centeredDeckUsesDatabaseModelIds() {
        var repository = mock(VehicleModelRepository.class);
        var car = VehicleModel.createForAdmin();
        car.setId(24L);
        car.setVehicleType("PASSENGER_CAR");
        car.setLengthMm(4700);
        car.setWidthMm(1820);
        car.setHeightMm(1480);
        when(repository.findAllById(any())).thenReturn(List.of(car));
        var service = new PlacementInputService(null, null, null, null, null, null,
                null, null, null, repository, null, null);
        var json = JsonMapper.builder().build();
        var decks = json.createArrayNode();
        var layout = decks.addObject().put("maxWeightKg", 175277)
                .putObject("layoutData").put("profile", "STERN_40");
        layout.putArray("boundary").addArray().add(-6400).add(0);
        var vehicles = json.createArrayNode();
        vehicles.addObject().put("vehicleModelId", 24);

        service.attachVirtualContract(decks, vehicles);

        // 중심 원점 갑판에서도 DB 모델의 제원과 분류가 전달되어야 한다.
        assertEquals("MEDIUM", layout.path("v74").path("vehicleTypes").path("24").asString());
        assertEquals(4700, layout.path("v74").path("vehicleDimensions").path("24").path("lengthMm").asInt());
    }

    @Test
    void includesModelsFromTheFullManifestWithoutChangingDeckGeometry() {
        var repository = mock(VehicleModelRepository.class);
        var car = VehicleModel.createForAdmin();
        car.setId(17L);
        car.setVehicleType("PASSENGER_CAR");
        car.setLengthMm(4910);
        car.setWidthMm(1860);
        car.setHeightMm(1445);
        var truck = VehicleModel.createForAdmin();
        truck.setId(2L);
        truck.setVehicleType("TRUCK");
        truck.setModelName("메가트럭 5톤");
        truck.setLengthMm(8660);
        truck.setWidthMm(2420);
        truck.setHeightMm(2660);
        when(repository.findAllById(any())).thenReturn(List.of(car, truck));
        // 테스트에 쓰지 않는 저장소는 비워 두고 차종 저장소만 주입한다.
        var service = new PlacementInputService(null, null, null, null, null, null,
                null, null, null, repository, null, null);
        var json = JsonMapper.builder().build();
        var decks = json.createArrayNode();
        var layout = decks.addObject().put("maxWeightKg", 175277)
                .putObject("layoutData").put("virtual_deck", true).put("profile", "STERN_40");
        var vehicles = json.createArrayNode();
        vehicles.addObject().put("vehicleModelId", 2);
        var manifest = json.createArrayNode();
        manifest.addObject().put("vehicleModelId", 17);

        service.attachVirtualContract(decks, vehicles, manifest);

        var types = layout.path("v74").path("vehicleTypes");
        assertEquals("MEDIUM", types.path("17").asString());
        assertEquals("TRUCK_5T", types.path("2").asString());
        assertEquals("STERN_40", layout.path("profile").asString());
        assertEquals(4910, layout.path("v74").path("vehicleDimensions").path("17").path("lengthMm").asInt());
    }
}
