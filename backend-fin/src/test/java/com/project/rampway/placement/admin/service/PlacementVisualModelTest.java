package com.project.rampway.placement.admin.service;

import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class PlacementVisualModelTest {
    @Test
    void attachesOnlyMasterVisualKeysWithoutChangingPhysicalInputs() {
        var repository = mock(VehicleModelRepository.class);
        var tractor = new VehicleModel();
        tractor.setId(4L);
        tractor.setVisualModelKey("tractor");
        var missingKey = new VehicleModel();
        missingKey.setId(20L);
        when(repository.findAllById(any())).thenReturn(List.of(tractor, missingKey));
        var service = new PlacementInputService(null, null, null, null, null, null, null,
                null, null, repository, null, null);
        var vehicles = JsonMapper.builder().build().createArrayNode();
        vehicles.addObject().put("id", 100).put("vehicleModelId", 4).put("lengthMm", 4855);
        vehicles.addObject().put("id", 101).put("vehicleModelId", 20);
        vehicles.addObject().put("id", 102);
        service.attachVisualModelKeys(vehicles);
        assertEquals("tractor", vehicles.get(0).path("visualModelKey").asString());
        assertEquals(4855, vehicles.get(0).path("lengthMm").asInt());
        assertTrue(vehicles.get(1).path("visualModelKey").isNull());
        assertTrue(vehicles.get(2).path("visualModelKey").isNull());
        verify(repository, times(1)).findAllById(any());
    }
}
