package com.project.rampway.placement.admin.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import static org.junit.jupiter.api.Assertions.*;

class PlacementCoordinateContractTest {
    @Test void fractionalMillimetresSurviveEngineResponseBinding() throws Exception {
        var mapper=new ObjectMapper();
        var move=mapper.readValue("""
                {"reservationVehicleId":4,"deckId":1,"xMm":3310,"yMm":9312.5,
                 "rotationDeg":0,"isFixed":false,"loadingOrder":1}
                """,PlacementService.Move.class);
        assertEquals(0,new BigDecimal("9312.5").compareTo(move.yMm()));
        assertEquals(0,new BigDecimal("3310").compareTo(move.xMm()));
    }
}
