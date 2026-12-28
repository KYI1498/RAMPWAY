package com.project.rampway.reservations.admin.service;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class VehicleOperationTimeTest {
    @Test
    void preservesChronologyWhenCheckInOrLoadingIsInTheFuture() {
        // 미래 접수와 승선 기록이 있으면 이후 작업 시각도 그보다 앞설 수 없다.
        var now = Instant.parse("2026-12-28T02:00:00Z");
        var checkIn = Instant.parse("2026-12-29T22:10:00Z");
        var loaded = checkIn.plusSeconds(30);
        assertEquals(checkIn, VehicleOperationQueries.operationTime(now, checkIn, null));
        assertEquals(loaded, VehicleOperationQueries.operationTime(now, checkIn, loaded));
        assertEquals(now, VehicleOperationQueries.operationTime(now, now.minusSeconds(1), null));
    }
}
