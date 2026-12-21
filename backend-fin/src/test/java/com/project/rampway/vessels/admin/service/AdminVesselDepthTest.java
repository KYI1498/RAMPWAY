package com.project.rampway.vessels.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.vessels.entity.Vessel;
import com.project.rampway.vessels.repository.VesselRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

// 선체 깊이의 누락·초기화·검증과 관리자 응답을 확인한다.
class AdminVesselDepthTest {
    @Test
    void patchPreservesClearsAndValidatesDepth() {
        var mapper = JsonMapper.builder().build();
        var repository = mock(VesselRepository.class);
        var vessel = Vessel.createForAdmin();
        vessel.updateDepthMm(3000);
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(vessel));
        when(repository.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
        var service = new AdminVesselService(repository, new JpaJson(mapper));

        assertEquals(3000, service.write(1L, mapper.readTree("{\"name\":\"선박\"}")).path("depthMm").asInt());
        assertEquals(3000, vessel.getDepthMm());
        assertTrue(service.write(1L, mapper.readTree("{\"depthMm\":null}")).path("depthMm").isNull());
        assertNull(vessel.getDepthMm());
        assertEquals(3100, service.write(1L, mapper.readTree("{\"depthMm\":3100}")).path("depthMm").asInt());
        for (String value : new String[]{"0", "-1", "1.5", "\"3000\"", "2147483648"}) {
            assertThrows(AdminRequestException.class,
                    () -> service.write(1L, mapper.readTree("{\"depthMm\":" + value + "}")));
        }
        assertEquals(3100, vessel.getDepthMm());
    }
}
