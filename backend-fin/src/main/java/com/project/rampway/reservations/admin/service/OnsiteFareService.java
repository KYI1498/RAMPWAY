package com.project.rampway.reservations.admin.service;

import static com.project.rampway.common.validation.RequestText.validText;
import static com.project.rampway.reservations.admin.service.AdminRequestExceptionFactory.conflict;
import static com.project.rampway.reservations.admin.service.AdminRequestExceptionFactory.error;
import static com.project.rampway.reservations.admin.service.AdminRequestExceptionFactory.invalidRequest;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.contact.PhoneNumbers;
import com.project.rampway.fares.repository.FareRepository;
import com.project.rampway.payments.repository.PaymentRepository;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Booking;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Line;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.PassengerInput;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Quote;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.VehicleInput;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

// 현장 예약의 기항지·마감·운임·차량 제원과 구간별 정원·중량을 확인해 실제 예약 금액을 계산한다.
@Service
public class OnsiteFareService {
    // 기존 승객 유형 허용 목록이다. 아래 숫자는 현재 용량 계산에 사용하지 않고 공통 loads.passengerWeightKg를 사용한다.
    private static final Map<String, BigDecimal> PASSENGER_WEIGHTS =
            Map.of(
                    "ADULT",
                    BigDecimal.valueOf(75),
                    "SENIOR",
                    BigDecimal.valueOf(70),
                    "CHILD",
                    BigDecimal.valueOf(35),
                    "INFANT",
                    BigDecimal.valueOf(10));
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final VesselRepository vessels;
    private final VehicleModelRepository models;
    private final FareRepository fares;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final PassengerRepository passengerRows;
    private final PaymentRepository payments;
    private final com.project.rampway.reservations.service.ReservationLoadProperties loads;

    public OnsiteFareService(
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VoyageSegmentRepository segments,
            VesselRepository vessels,
            VehicleModelRepository models,
            FareRepository fares,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            PassengerRepository passengerRows,
            PaymentRepository payments, com.project.rampway.reservations.service.ReservationLoadProperties loads) {
        this.voyages = voyages;
        this.stops = stops;
        this.segments = segments;
        this.vessels = vessels;
        this.models = models;
        this.fares = fares;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.passengerRows = passengerRows;
        this.payments = payments;
        this.loads = loads;
    }

    // 기항지 순서·마감·운임·차량 제원과 구간별 정원·중량·중복 차량을 검증하여 현장 예약 금액을 서버에서 계산한다.
    public Priced price(Booking input, boolean lockVoyage) {
        if (input == null
                || !validText(input.bookerName(), 50)
                || input.voyageId() == null
                || input.boardingStopId() == null
                || input.disembarkingStopId() == null
                || input.passengers() == null
                || input.passengers().isEmpty()
                || input.passengers().size() > 100
                || input.vehicles() == null
                || input.vehicles().size() > 10
                || PhoneNumbers.normalize(input.bookerPhone()) == null) {
            throw invalidRequest();
        }
        if (input.bookerEmail() == null
                || input.bookerEmail().length() > 255
                || !input.bookerEmail().matches("[^ @]+@[^ @]+[.][^ @]+")) {
            throw invalidRequest();
        }
        Route route = route(input, lockVoyage);
        if (lockVoyage && segments.lockBookingSegments(input.voyageId(), route.boardOrder(), route.leaveOrder()).size()
                != route.leaveOrder() - route.boardOrder()) throw conflict("RESERVATION_CLOSED", "예약 구간이 변경되었습니다.");
        List<PricedPassenger> passengers = new ArrayList<>();
        List<PricedVehicle> vehicles = new ArrayList<>();
        List<Line> lines = new ArrayList<>();
        BigDecimal load = BigDecimal.ZERO;
        long total = 0;
        LocalDate today = route.operationDate();
        for (PassengerInput item : input.passengers()) {
            if (item == null
                    || !validText(item.name(), 50)
                    || item.birthDate() == null
                    || item.birthDate().isAfter(today)
                    || item.passengerType() == null
                    || !PASSENGER_WEIGHTS.containsKey(item.passengerType())
                    || item.fareId() == null) {
                throw invalidRequest();
            }
            BigDecimal weight = loads.passengerWeightKg();
            if (weight == null || weight.signum() <= 0) throw conflict("CAPACITY_POLICY_UNAVAILABLE", "여객 기준 중량이 설정되지 않았습니다.");
            long amount = fare(route, item.fareId(), "PASSENGER", item.passengerType(), lockVoyage);
            load = load.add(weight);
            total = addAmount(total, amount);
            passengers.add(new PricedPassenger(item, weight, amount));
            lines.add(new Line(item.passengerType(), item.fareId(), amount));
        }
        var plates = new HashSet<String>();
        var drivers = new HashSet<Integer>();
        for (VehicleInput item : input.vehicles()) {
            if (item == null
                    || item.registeredVehicleId() != null
                    || !validText(item.plateNumber(), 30)
                    || item.driverPassengerIndex() == null
                    || item.driverPassengerIndex() < 0
                    || item.driverPassengerIndex() >= passengers.size()
                    || !drivers.add(item.driverPassengerIndex())
                    || item.vehicleModelId() == null
                    || item.fareId() == null
                    || item.declaredWeightKg() == null
                    || item.declaredWeightKg().signum() <= 0
                    || item.declaredWeightKg().stripTrailingZeros().scale() > 3) {
                throw invalidRequest();
            }
            String plate =
                    item.plateNumber().replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
            if (!validText(plate, 20) || !plates.add(plate)) {
                throw invalidRequest();
            }
            VehicleModel model = model(item.vehicleModelId(), lockVoyage);
            BigDecimal weight = item.declaredWeightKg();
            if (weight.compareTo(model.curb()) < 0
                    || (model.maxWeight() != null && weight.compareTo(model.maxWeight()) > 0)) {
                throw invalidRequest();
            }
            // 신고 중량의 범위를 확인한 뒤 예약 용량은 온라인·공간 정책과 같은 모델 최대중량으로 확보한다.
            // 신고값만으로 자리를 적게 점유하도록 낮출 수 없으며 원래 신고값은 현장 요청 이력에 남는다.
            if (model.maxWeight() == null || model.maxWeight().signum() <= 0) throw invalidRequest();
            weight = model.maxWeight();
            if (weight.compareTo(route.maxVehicleWeight()) > 0) {
                throw conflict("CAPACITY_EXCEEDED", "The vehicle exceeds the vessel weight limit.");
            }
            long amount = fare(route, item.fareId(), "VEHICLE", model.type(), lockVoyage);
            load = load.add(weight);
            total = addAmount(total, amount);
            vehicles.add(new PricedVehicle(item, model, plate, amount));
            lines.add(new Line(model.type(), item.fareId(), amount));
        }
        capacity(input.voyageId(), route, passengers.size(), vehicles.size(), load, plates);
        return new Priced(
                new Quote(
                        input.voyageId(),
                        input.boardingStopId(),
                        input.disembarkingStopId(),
                        total,
                        lines),
                route.boardOrder(),
                route.leaveOrder(),
                route.deadline(),
                passengers,
                vehicles);
    }

    // 승하선 기항지가 같은 운항에 속하고 방문 순서·마감·승하선 허용 상태가 유효한지 확인한다.
    private Route route(Booking input, boolean lock) {
        var v =
                (lock
                                ? voyages.findByIdForUpdate(input.voyageId())
                                : voyages.findById(input.voyageId()))
                        .orElseThrow(AdminRequestExceptionFactory::notFound);
        var vessel = vessels.findById(v.getVesselId()).orElseThrow();
        var board =
                stops.findById(input.boardingStopId())
                        .orElseThrow(AdminRequestExceptionFactory::notFound);
        var leave =
                stops.findById(input.disembarkingStopId())
                        .orElseThrow(AdminRequestExceptionFactory::notFound);
        if (!board.getVoyageId().equals(v.getId())
                || !leave.getVoyageId().equals(v.getId())
                || board.getStopOrder() >= leave.getStopOrder())
            throw error(HttpStatus.BAD_REQUEST, "INVALID_STOP_PAIR", "승하선 기항지를 확인해 주세요.");
        Instant deadline =
                board.getBoardingDeadlineAt() == null
                        ? board.getScheduledDepartureAt()
                        : board.getBoardingDeadlineAt();
        boolean open =
                "ACTIVE".equals(vessel.getStatus())
                        && List.of("SCHEDULED", "BOARDING", "DELAYED").contains(v.getStatus())
                        && Boolean.TRUE.equals(board.getBoardingAllowed())
                        && Boolean.TRUE.equals(leave.getAlightingAllowed())
                        && !"CANCELLED".equals(board.getStatus())
                        && !"CANCELLED".equals(leave.getStatus())
                        && board.getActualDepartureAt() == null
                        && deadline != null
                        && deadline.isAfter(Instant.now().truncatedTo(MICROS));
        if (!open) throw conflict("RESERVATION_CLOSED", "현장 예약이 마감되었습니다.");
        return new Route(
                board.getStopOrder(),
                leave.getStopOrder(),
                board.getPortId(),
                leave.getPortId(),
                deadline.atOffset(ZoneOffset.UTC),
                v.getOperationDate(),
                vessel.getMaxPassengers(),
                vessel.getMaxVehicles(),
                vessel.getMaxVehicleWeightKg(),
                vessel.getMaxTotalLoadKg(),
                true);
    }

    // 겹치는 운항 구간별로 기존 예약과 결제 승인 진행 건의 점유량을 합산해 정원·중량 초과와 중복 차량 예약을 막는다.
    private void capacity(
            long voyageId,
            Route route,
            int passengerCount,
            int vehicleCount,
            BigDecimal load,
            HashSet<String> plates) {
        var routeSegments =
                segments.findByVoyageId(voyageId).stream()
                        .filter(
                                s ->
                                        s.getSegmentOrder() >= route.boardOrder()
                                                && s.getSegmentOrder() < route.leaveOrder())
                        .toList();
        if (routeSegments.size() != route.leaveOrder() - route.boardOrder()
                || routeSegments.stream().anyMatch(s -> !"OPEN".equals(s.getStatus())))
            throw conflict("RESERVATION_CLOSED", "예약할 수 없는 운항 구간입니다.");
        var bookings =
                reservations.findByVoyageId(voyageId).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED", "COMPLETED")
                                                        .contains(r.getStatus())
                                                || "PENDING".equals(r.getStatus())
                                                        && ((r.getExpiresAt() != null
                                                                        && r.getExpiresAt()
                                                                                .isAfter(
                                                                                        Instant
                                                                                                .now()))
                                                                || payments
                                                                        .findByReservationIdOrderById(
                                                                                r.getId())
                                                                        .stream()
                                                                        .anyMatch(
                                                                                p ->
                                                                                        "PENDING"
                                                                                                        .equals(
                                                                                                                p
                                                                                                                        .getStatus())
                                                                                                && p
                                                                                                                .getPaymentKey()
                                                                                                        != null)))
                        .toList();
        for (var segment : routeSegments) {
            long usedPassengers = 0, usedVehicles = 0;
            BigDecimal weight = BigDecimal.ZERO;
            for (var r : bookings) {
                if (r.getBoardingStopOrder() > segment.getSegmentOrder()
                        || r.getAlightingStopOrder() <= segment.getSegmentOrder()) continue;
                for (var p : passengerRows.findByReservationId(r.getId()))
                    if (!List.of("CANCELLED", "NO_SHOW").contains(p.getStatus())) {
                        usedPassengers++;
                        weight = weight.add(p.getEstimatedWeightKg());
                    }
                for (var v : vehicles.findByReservationId(r.getId()))
                    if (!List.of("CANCELLED", "NO_SHOW").contains(v.getStatus())) {
                        usedVehicles++;
                        weight =
                                weight.add(
                                        v.getActualWeightKg() == null
                                                ? v.getWeightKg()
                                                : v.getActualWeightKg());
                        if (plates.contains(v.getPlateNumber()))
                            throw conflict("VEHICLE_ALREADY_RESERVED", "동일 구간에 이미 예약한 차량입니다.");
                    }
            }
            if (usedPassengers + passengerCount > route.maxPassengers()
                    || usedVehicles + vehicleCount > route.maxVehicles()
                    || weight.add(load).compareTo(route.maxWeight()) > 0)
                throw conflict("CAPACITY_EXCEEDED", "구간별 잔여 정원 또는 중량이 부족합니다.");
        }
    }

    private long fare(Route route, long id, String type, String category, boolean lock) {
        var fare =
                (lock ? fares.findByIdForUpdate(id) : fares.findById(id))
                        .filter(
                                f ->
                                        f.getDeparturePortId() == route.boardPort()
                                                && f.getArrivalPortId() == route.leavePort()
                                                && type.equals(f.getFareType())
                                                && category.equals(f.getCategory())
                                                && "ACTIVE".equals(f.getStatus()))
                        .orElseThrow(() -> conflict("FARE_CHANGED", "선택한 운임을 사용할 수 없습니다."));
        return fare.getAmount();
    }

    private VehicleModel model(long id, boolean lock) {
        var m =
                (lock ? models.findByIdForUpdate(id) : models.findById(id))
                        .orElseThrow(AdminRequestExceptionFactory::notFound);
        return new VehicleModel(
                m.getVehicleType(),
                m.getLengthMm(),
                m.getWidthMm(),
                m.getHeightMm(),
                m.getCurbWeightKg(),
                m.getMaxWeightKg());
    }

    private static long addAmount(long total, long amount) {
        try {
            return Math.addExact(total, amount);
        } catch (ArithmeticException error) {
            throw conflict("FARE_CHANGED", "The total fare is out of range.");
        }
    }

    private static OffsetDateTime earlier(OffsetDateTime first, OffsetDateTime second) {
        return first.isBefore(second) ? first : second;
    }

    private record Route(
            int boardOrder,
            int leaveOrder,
            long boardPort,
            long leavePort,
            OffsetDateTime deadline,
            LocalDate operationDate,
            int maxPassengers,
            int maxVehicles,
            BigDecimal maxVehicleWeight,
            BigDecimal maxWeight,
            boolean bookable) {}

    public record Priced(
            Quote quote,
            int boardOrder,
            int leaveOrder,
            OffsetDateTime deadline,
            List<PricedPassenger> passengers,
            List<PricedVehicle> vehicles) {}

    public record PricedPassenger(PassengerInput input, BigDecimal weight, long amount) {}

    public record PricedVehicle(
            VehicleInput input, VehicleModel model, String plate, long amount) {}

    public record VehicleModel(
            String type,
            int length,
            int width,
            int height,
            BigDecimal curb,
            BigDecimal maxWeight) {}

    private record Usage(
            String status, long passengers, long vehicles, BigDecimal weight, String[] plates) {}
}
