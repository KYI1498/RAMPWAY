package com.project.rampway.reservations.admin.service;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.placement.admin.service.PlacementPlanService;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.stowage.v74.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;
import com.project.rampway.stowage.v74.ZonePlan.Point;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** Rechecks the approved unload path against the cars still physically recorded on board. */
@Service
public class LiveUnloadPathService {
    private final ReservationVehicleRepository vehicles;
    private final ReservationRepository reservations;
    private final VoyageStopRepository stops;
    private final VehicleModelRepository models;
    private final PlacementPlanService plans;

    public LiveUnloadPathService(ReservationVehicleRepository vehicles, ReservationRepository reservations,
            VoyageStopRepository stops, VehicleModelRepository models, PlacementPlanService plans) {
        this.vehicles = vehicles;
        this.reservations = reservations;
        this.stops = stops;
        this.models = models;
        this.plans = plans;
    }

    // Called while the voyage is locked by the operation service.
    public long verify(long voyage, long stop, long vehicle) {
        var visits = stops.findByVoyageIdOrderByStopOrderAsc(voyage);
        var current = visits.stream().filter(s -> s.getId() == stop).findFirst().orElseThrow(LiveUnloadPathService::unverified);
        var visited = visits.stream().filter(s -> s.getStopOrder() <= current.getStopOrder())
                .map(s -> s.getId()).toList();
        var positions = plans.approvedPositions(voyage, visited);
        var loaded = vehicles.findByVoyageId(voyage).stream()
                .filter(v -> "LOADED".equals(v.getStatus())).toList();
        var bookings = new HashMap<Long, com.project.rampway.reservations.entity.Reservation>();
        reservations.findAllById(loaded.stream().map(ReservationVehicle::getReservationId).distinct().toList())
                .forEach(r -> bookings.put(r.getId(), r));
        var vehicleModels = new HashMap<Long, com.project.rampway.vehicles.entity.VehicleModel>();
        models.findAllById(loaded.stream().map(ReservationVehicle::getVehicleModelId)
                .filter(Objects::nonNull).distinct().toList()).forEach(m -> vehicleModels.put(m.getId(), m));
        var active = new ArrayList<Car>();
        Car target = null;
        Long deck = null;
        for (var v : loaded) {
            var p = positions.get(v.getId());
            if (!matches(v, p)) throw unverified();
            var booking = bookings.get(v.getReservationId());
            if (booking == null) throw unverified();
            var model = vehicleModels.get(v.getVehicleModelId());
            var type = V74VehicleModelClassifier.classify(model);
            var weight = v.getActualWeightKg();
            if (type == null || weight == null || weight.signum() <= 0
                    || !Objects.equals(v.getLengthMm(), p.getLengthMm())
                    || !Objects.equals(v.getWidthMm(), p.getWidthMm())
                    || !Objects.equals(v.getHeightMm(), p.getHeightMm())
                    || p.getWeightKg() == null || weight.compareTo(p.getWeightKg()) != 0
                    || (deck != null && !deck.equals(p.getVesselDeckId()))
                    || booking.getBoardingStopOrder() == null || booking.getAlightingStopOrder() == null) throw unverified();
            deck = p.getVesselDeckId();
            var priority = switch (Objects.toString(v.getAllocatedSpacePool(), "")) {
                case "WHITELIST" -> PriorityType.WHITELIST;
                case "ISLAND_RESIDENT" -> PriorityType.RESIDENT;
                case "GENERAL" -> PriorityType.GENERAL;
                default -> throw unverified();
            };
            var spec = new StowageEngine.Vehicle(v.getId(), type, priority, p.getLengthMm(), p.getWidthMm(),
                    p.getHeightMm(), weight.doubleValue(), booking.getBoardingStopOrder(), booking.getAlightingStopOrder());
            var car = new Car(spec, p.getXMm().doubleValue() - 6400, p.getYMm().doubleValue(), -1, List.of());
            active.add(car);
            if (v.getId() == vehicle) target = car;
        }
        if (target == null || target.v().exit() != current.getStopOrder()) throw unverified();
        var targetVehicle = loaded.stream().filter(v -> v.getId() == vehicle).findFirst().orElseThrow(LiveUnloadPathService::unverified);
        var source = plans.approvedUnloadSource(voyage, visited, stop, vehicle, targetVehicle.getActualPosition())
                .orElseThrow(() -> new AdminRequestException(HttpStatus.CONFLICT, "UNLOAD_PROOF_EVENT_MISSING",
                        "실제 선내 좌표와 일치하는 승인 계획에 현재 기항지 하선 proof가 없습니다. 배치안을 다시 검증해 주세요."));
        // 하선 순서는 현재 기항지의 실제 선적 차량과 승인 proof를 기준으로 확인한다.
        int order = unloadOrder(source);
        if (order <= 0) throw unverified();
        for (var other : loaded) {
            var booking = bookings.get(other.getReservationId());
            if (booking == null || !Objects.equals(booking.getAlightingStopOrder(), current.getStopOrder())) continue;
            if (other.getId() == vehicle) continue;
            var otherSource = plans.approvedUnloadSource(voyage, visited, stop, other.getId(), other.getActualPosition())
                    .orElseThrow(LiveUnloadPathService::unverified);
            int otherOrder = unloadOrder(otherSource);
            if (otherOrder <= 0 || otherOrder == order) throw unverified();
            if (otherOrder < order)
                throw new AdminRequestException(HttpStatus.CONFLICT, "UNLOAD_ORDER_REQUIRED",
                        "하선 순서 " + otherOrder + "번 차량을 먼저 처리해 주세요.");
        }
        var position = source.position();
        var validation = source.validation();
        for (var event : validation.path("routeProof").path("events")) {
            if (event.path("stopId").asLong(-1) != stop || event.path("reservationVehicleId").asLong(-1) != vehicle
                    || !"UNLOAD".equals(event.path("action").asString()) || !event.path("verified").asBoolean(false)) continue;
            if (!FreeSpaceAccess.POLICY.equals(event.path("policy").asString())
                    || event.path("rotationDeg").asInt(-1) != 0
                    || event.path("xMm").asDouble(Double.NaN) != position.getXMm().doubleValue()
                    || event.path("yMm").asDouble(Double.NaN) != position.getYMm().doubleValue()
                    || event.path("lengthMm").asInt() != position.getLengthMm()
                    || event.path("widthMm").asInt() != position.getWidthMm()
                    || event.path("heightMm").asInt() != position.getHeightMm()
                    || event.path("gateYmm").asDouble(Double.NaN) != 0
                    || !event.path("gateMinXMm").isNumber() || !event.path("gateMaxXMm").isNumber()) throw unverified();
            try {
                var gate = new FreeSpaceAccess.Gate(event.path("gateMinXMm").asDouble() - 6400,
                        event.path("gateMaxXMm").asDouble() - 6400, 0);
                var points = new ArrayList<Point>();
                for (var point : event.path("waypoints")) {
                    if (!point.path("xMm").isNumber() || !point.path("yMm").isNumber()) throw unverified();
                    points.add(new Point(point.path("xMm").asDouble() - 6400, point.path("yMm").asDouble()));
                }
                // Check the recorded proof's geometry and identity here. The live transit
                // planner checks occupancy and may find a different route before completion.
                FreeSpaceAccess.verifyRecordedUnload(current.getStopOrder(), event.path("eventSequence").asInt(),
                        target, gate, List.of(target), points);
                return position.getPlacementPlanId();
            } catch (IllegalArgumentException ex) {
                var blockers = FreeSpaceVerifier.blockingVehicleIds(
                        eventPoints(event), target, active);
                var remaining = active.stream().map(c -> c.v().id()).filter(id -> id != vehicle).sorted().toList();
                throw new AdminRequestException(HttpStatus.CONFLICT, "UNLOAD_PATH_BLOCKED",
                        "차량 " + vehicle + " · 승인 계획 " + position.getPlacementPlanId()
                        + " · 경로 검증 실패 " + ex.getMessage() + " · 차단 차량 " + blockers
                        + " · 남은 차량 " + remaining,
                        Map.of("vehicleId", vehicle, "proofPlanId", position.getPlacementPlanId(),
                                "eventSequence", event.path("eventSequence").asInt(),
                                "reason", Objects.toString(ex.getMessage(), "PATH_INVALID"),
                                "blockingVehicleIds", blockers, "remainingVehicleIds", remaining));
            }
        }
        throw unverified();
    }

    private static int unloadOrder(PlacementPlanService.UnloadSource source) {
        int order = source.event().path("actionOrder").asInt(-1);
        return order > 0 ? order : Objects.requireNonNullElse(source.position().getUnloadingOrder(), -1);
    }

    private static List<Point> eventPoints(tools.jackson.databind.JsonNode event) {
        var points = new ArrayList<Point>();
        for (var point : event.path("waypoints"))
            points.add(new Point(point.path("xMm").asDouble() - 6400, point.path("yMm").asDouble()));
        return points;
    }

    private static boolean matches(ReservationVehicle v, VehiclePlacement p) {
        var a = v.getActualPosition();
        return p != null && p.getXMm() != null && p.getYMm() != null && a != null
                && a.path("deckId").isIntegralNumber() && a.path("deckId").asLong() == p.getVesselDeckId()
                && a.path("xMm").isNumber() && a.path("yMm").isNumber()
                && a.path("xMm").decimalValue().compareTo(p.getXMm()) == 0
                && a.path("yMm").decimalValue().compareTo(p.getYMm()) == 0
                && a.path("rotationDeg").isIntegralNumber() && a.path("rotationDeg").asInt() == 0;
    }

    private static AdminRequestException unverified() {
        return new AdminRequestException(HttpStatus.CONFLICT, "UNLOAD_PATH_UNVERIFIED",
                "현재 선적 위치와 승인된 하선 경로를 확인할 수 없습니다.");
    }
}
