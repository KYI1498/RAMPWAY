package com.project.rampway.reservations.admin.service;

import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.reservations.admin.dto.ScaleStatus;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.voyages.repository.VoyageStopRepository;

import org.springframework.stereotype.Service;

import java.util.*;

// 항구에 설정된 계근기와 배정 차량의 실측 중량으로 대기·측정·완료 상태를 계산한다.
@Service
public class ScaleStatusQueries {
    private final VoyageStopRepository stops;
    private final PortRepository ports;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;

    public ScaleStatusQueries(
            VoyageStopRepository stops,
            PortRepository ports,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles) {
        this.stops = stops;
        this.ports = ports;
        this.reservations = reservations;
        this.vehicles = vehicles;
    }

    // 항구 장비 설정과 접수 차량을 대조해 AVAILABLE·MEASURING·COMPLETED 상태를 계산한다.
    public List<ScaleStatus> list(long stop) {
        var current = stops.findById(stop).orElseThrow();
        var config =
                ports.findById(current.getPortId())
                        .orElseThrow()
                        .getEquipmentConfig()
                        .path("scales");
        var ids =
                stops.findAll((r, q, cb) -> cb.equal(r.get("portId"), current.getPortId())).stream()
                        .map(s -> s.getId())
                        .collect(java.util.stream.Collectors.toSet());
        var bookings =
                reservations.findAll((r, q, cb) -> r.get("boardingStopId").in(ids)).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED")
                                                .contains(r.getStatus()))
                        .map(r -> r.getId())
                        .collect(java.util.stream.Collectors.toSet());
        var candidates =
                vehicles.findAll((r, q, cb) -> r.get("reservationId").in(bookings)).stream()
                        .filter(
                                v ->
                                        "CHECKED_IN".equals(v.getStatus())
                                                && !"TEMP_EXIT".equals(v.getYardState()))
                        .sorted(Comparator.comparing(ReservationVehicle::getId))
                        .toList();
        var codes = new ArrayList<String>();
        config.fieldNames().forEachRemaining(codes::add);
        return codes.stream()
                .sorted()
                .map(
                        code -> {
                            var vehicle =
                                    candidates.stream()
                                            .filter(v -> code.equals(v.getScaleCode()))
                                            .findFirst();
                            if (vehicle.isEmpty())
                                return new ScaleStatus(code, "AVAILABLE", null, null, null);
                            var v = vehicle.get();
                            return new ScaleStatus(
                                    code,
                                    v.getActualWeightKg() == null ? "MEASURING" : "COMPLETED",
                                    v.getId(),
                                    v.getPlateNumber(),
                                    v.getActualWeightKg());
                        })
                .toList();
    }
}
