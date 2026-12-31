package com.project.rampway.reservations.service;

import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.vehicles.service.VehicleService;
import java.math.BigDecimal;

/** 로컬 시연에서 지정 번호판에만 합성 계근값을 적용한다. 운영 실측용으로 사용하지 않는다. */
public final class DemoVehicleWeight {
    private DemoVehicleWeight() {}

    public static void apply(boolean enabled, ReservationVehicle vehicle) {
        if (enabled && "81고5020".equals(VehicleService.normalizePlate(vehicle.getPlateNumber()))
                && vehicle.getActualWeightKg() == null) {
            vehicle.setActualWeightKg(new BigDecimal("1620.000"));
        }
    }
}
