package com.project.rampway.stowage.v74;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.vehicles.entity.VehicleModel;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

class V74VehicleModelClassifierTest {
    @Test
    void seedModelsUseDimensionsAndCategoryRegardlessOfDatabaseId() {
        assertEquals(VehicleType.SMALL, classify("PASSENGER_CAR", "S40-DEMO-20261230-SMALL", 3595, 1595, 1460));
        assertEquals(VehicleType.MEDIUM, classify("PASSENGER_CAR", "S40-DEMO-20261230-MEDIUM", 4845, 1835, 1455));
        assertEquals(VehicleType.SMALL, classify("PASSENGER_CAR", "레이", 3595, 1595, 1700));
        assertEquals(VehicleType.LARGE, classify("PASSENGER_CAR", "에쿠스", 5460, 1900, 1495));
        assertEquals(VehicleType.TRUCK_25T, classify("TRUCK", "엑시언트 25톤 카고", 12630, 2495, 2980));
        assertEquals(VehicleType.MIXER, classify("TRUCK", "콘크리트 믹서트럭", 8315, 2490, 3835));
        assertEquals(VehicleType.EXCAVATOR, classify("OTHER", "굴착기", 11110, 3340, 4300));
        assertNull(classify("TRUCK", "미분류 차량", 8000, 2400, 3000));
    }

    @Test
    void signedContractUsesDatabaseDimensionsAndRejectsMismatches() {
        var json = new ObjectMapper();
        var rows = json.createArrayNode();
        var row = rows.addObject().put("id", 500).put("vehicleModelId", 1)
                .put("vehicleType", "PASSENGER_CAR").put("lengthMm", 3595)
                .put("widthMm", 1595).put("heightMm", 1460);
        var contract = json.createObjectNode().put("sourceContract", "RAMPWAY_SIGNED_VIRTUAL_V1");
        contract.putObject("vehicleTypes").put("1", "SMALL");
        contract.putObject("vehicleDimensions").putObject("1")
                .put("lengthMm", 3595).put("widthMm", 1595).put("heightMm", 1460);
        assertDoesNotThrow(() -> V74PlacementAdapter.verifyVehicleModelContract(rows, contract));
        row.put("heightMm", 2000);
        assertEquals("VEHICLE_MODEL_DIMENSIONS_MISMATCH", assertThrows(AdminRequestException.class,
                () -> V74PlacementAdapter.verifyVehicleModelContract(rows, contract)).code());
        row.put("vehicleModelId", 99);
        var error = assertThrows(AdminRequestException.class, () -> V74PlacementAdapter.verifyVehicleModelContract(rows, contract));
        assertEquals("UNMAPPED_VEHICLE_TYPE", error.code());
        assertEquals(422, error.status().value());
        assertTrue(error.getMessage().contains("vehicleModelId=99"));
        assertTrue(error.getMessage().contains("vehicleId=500"));
    }

    private VehicleType classify(String type, String name, int length, int width, int height) {
        var model = VehicleModel.createForAdmin();
        model.setVehicleType(type);
        model.setModelName(name);
        model.setLengthMm(length);
        model.setWidthMm(width);
        model.setHeightMm(height);
        return V74VehicleModelClassifier.classify(model);
    }
}
