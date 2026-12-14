package com.project.rampway.reservation.service;

import com.project.rampway.common.contact.PhoneNumbers;
import com.project.rampway.guest.exception.GuestVerificationException;
import com.project.rampway.guest.service.GuestAccess;
import com.project.rampway.guest.service.GuestVerificationService;
import com.project.rampway.payment.dto.GuestPaymentDtos.PaymentView;
import com.project.rampway.reservation.dto.GuestBookingDtos.Booking;
import com.project.rampway.reservation.dto.GuestBookingDtos.Created;
import com.project.rampway.reservation.dto.GuestBookingDtos.Detail;
import com.project.rampway.reservation.dto.GuestBookingDtos.Line;
import com.project.rampway.reservation.dto.GuestBookingDtos.Passenger;
import com.project.rampway.reservation.dto.GuestBookingDtos.PassengerInput;
import com.project.rampway.reservation.dto.GuestBookingDtos.Quote;
import com.project.rampway.reservation.dto.GuestBookingDtos.Vehicle;
import com.project.rampway.reservation.dto.GuestBookingDtos.VehicleInput;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.project.rampway.common.validation.RequestText.validText;
import static com.project.rampway.guest.exception.GuestVerificationException.conflict;
import static com.project.rampway.guest.exception.GuestVerificationException.error;
import static com.project.rampway.guest.exception.GuestVerificationException.invalidRequest;
import static com.project.rampway.guest.exception.GuestVerificationException.notFound;

/** 비회원 예약의 운임·수용량을 확인하고 예약 생성과 조회를 처리합니다. */
@Service
public class GuestReservations {
    private static final Map<String, BigDecimal> PASSENGER_WEIGHTS = Map.of(
            "ADULT", BigDecimal.valueOf(75), "SENIOR", BigDecimal.valueOf(70),
            "CHILD", BigDecimal.valueOf(35), "INFANT", BigDecimal.valueOf(10));
    private final JdbcTemplate jdbc;
    private final GuestAccess access;

    GuestReservations(JdbcTemplate jdbc, GuestAccess access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    /** 운임과 가용 수용량을 읽기 스냅샷에서 확인하며 자리를 확보하지 않습니다. */
    @Transactional(readOnly = true, isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Quote quote(String authorization, Booking input) {
        // 견적 조회는 운항편을 잠그거나 수용량을 확보하지 않습니다.
        return price(input, access.create(authorization, false), false).quote();
    }

    /** 게스트 토큰과 운항편을 잠그고 현재 운임과 수용량을 확인한 뒤 예약을 생성합니다. */
    @Transactional
    public Created create(String authorization, Booking input) {
        // 같은 CREATE 토큰이 동시에 사용돼도 예약을 한 건만 생성하도록 세션 행을 먼저 잠근다.
        GuestAccess.Session session = access.create(authorization, true);
        Priced priced = price(input, session, true);
        if (input.expectedTotalAmount() == null || input.expectedTotalAmount() < 0) {
            throw invalidRequest();
        }
        if (input.expectedTotalAmount() != priced.quote().totalAmount()) {
            throw conflict("FARE_CHANGED", "The current fare differs from the expected total.");
        }
        OffsetDateTime now = jdbc.queryForObject("SELECT clock_timestamp()", OffsetDateTime.class);
        if (!now.isBefore(session.expiresAt())) {
            throw error(HttpStatus.UNAUTHORIZED, "INVALID_GUEST_TOKEN", "The guest token has expired.");
        }
        if (!now.isBefore(priced.deadline())) {
            throw conflict("RESERVATION_CLOSED", "Boarding reservations are closed.");
        }
        boolean free = priced.quote().totalAmount() == 0;
        String number = "RW-" + UUID.randomUUID().toString().replace("-", "");
        long reservationId = jdbc.queryForObject("""
                INSERT INTO public.reservations
                    (reservation_number, booker_type, voyage_id, boarding_stop_id, boarding_stop_order,
                     alighting_stop_id, alighting_stop_order, booker_name, booker_phone, booker_email,
                     total_amount, status, expires_at, confirmed_at)
                VALUES (?, 'GUEST', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, number, input.voyageId(), input.boardingStopId(), priced.boardOrder(),
                input.disembarkingStopId(), priced.leaveOrder(), input.bookerName().strip(), PhoneNumbers.normalize(input.bookerPhone()),
                session.email(), priced.quote().totalAmount(), free ? "CONFIRMED" : "PENDING",
                free ? null : earlier(now.plusMinutes(15), priced.deadline()), free ? now : null);
        List<Long> passengerIds = new ArrayList<>();
        for (PricedPassenger passenger : priced.passengers()) {
            PassengerInput item = passenger.input();
            passengerIds.add(jdbc.queryForObject("""
                    INSERT INTO public.passengers
                        (reservation_id, fare_id, name, birth_date, passenger_type, estimated_weight_kg, fare_amount)
                    VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, reservationId, item.fareId(), item.name().strip(), item.birthDate(),
                    item.passengerType(), passenger.weight(), passenger.amount()));
        }
        for (PricedVehicle vehicle : priced.vehicles()) {
            VehicleInput item = vehicle.input();
            VehicleModel model = vehicle.model();
            jdbc.update("""
                    INSERT INTO public.reservation_vehicles
                        (reservation_id, voyage_id, booker_type, driver_passenger_id, fare_id, plate_number,
                         vehicle_type, length_mm, width_mm, height_mm, weight_kg, fare_amount, spec_source)
                    VALUES (?, ?, 'GUEST', ?, ?, ?, ?, ?, ?, ?, ?, ?, 'API')
                    """, reservationId, input.voyageId(), passengerIds.get(item.driverPassengerIndex()),
                    item.fareId(), vehicle.plate(), model.type(), model.length(), model.width(), model.height(),
                    item.declaredWeightKg(), vehicle.amount());
        }
        if (free) {
            issueTickets(reservationId);
        }
        // 예약 저장, CREATE 소비, MANAGE 발급을 같은 트랜잭션에서 처리한다.
        jdbc.update("UPDATE public.guest_booking_sessions SET consumed_at = ? WHERE id = ?", now, session.id());
        String token = access.issue(session.challengeId(), "MANAGE", session.email(), reservationId, now);
        return new Created(detail(reservationId), token, "MANAGE", GuestAccess.TOKEN_SECONDS);
    }

    @Transactional(readOnly = true)
    public Detail currentReservation(String authorization) {
        return detail(access.manage(authorization));
    }

    @Transactional(readOnly = true)
    public Detail detail(String authorization, long id) {
        access.requireReservation(access.manage(authorization), id);
        return detail(id);
    }

    @Transactional(readOnly = true)
    public List<Passenger> passengers(String authorization, long id) {
        access.requireReservation(access.manage(authorization), id);
        return passengers(id);
    }

    @Transactional(readOnly = true)
    public List<Vehicle> vehicles(String authorization, long id) {
        access.requireReservation(access.manage(authorization), id);
        return vehicles(id);
    }

    public Booked lock(long reservationId) {
        // 정원과 예약 상태를 변경하는 작업은 운항 행, 예약 행 순서로 잠근다.
        jdbc.query("""
                SELECT v.id FROM public.voyages v JOIN public.reservations r ON r.voyage_id = v.id
                WHERE r.id = ? AND r.booker_type = 'GUEST' FOR UPDATE OF v
                """, (row, index) -> row.getLong(1), reservationId).stream().findFirst().orElseThrow(GuestVerificationException::notFound);
        return booked(reservationId, true);
    }

    public void confirm(long reservationId) {
        jdbc.update("""
                UPDATE public.reservations SET status = 'CONFIRMED', confirmed_at = clock_timestamp(),
                    updated_at = clock_timestamp() WHERE id = ?
                """, reservationId);
        issueTickets(reservationId);
    }

    private void issueTickets(long id) {
        jdbc.update("""
                UPDATE public.passengers SET ticket_number = 'RW-T-' || id
                WHERE reservation_id = ? AND status = 'RESERVED' AND ticket_number IS NULL
                """, id);
    }

    private Priced price(Booking input, GuestAccess.Session session, boolean lockVoyage) {
        if (input == null || !validText(input.bookerName(), 50) || input.voyageId() == null
                || input.boardingStopId() == null || input.disembarkingStopId() == null
                || input.passengers() == null || input.passengers().isEmpty()
                || input.vehicles() == null || input.vehicles().size() > 1
                || PhoneNumbers.normalize(input.bookerPhone()) == null) {
            throw invalidRequest();
        }
        if (input.bookerEmail() != null
                && !session.email().equals(GuestVerificationService.normalizeEmail(input.bookerEmail()))) {
            throw error(HttpStatus.FORBIDDEN, "GUEST_EMAIL_MISMATCH", "The verified email does not match the booking.");
        }
        Route route = route(input, lockVoyage);
        List<PricedPassenger> passengers = new ArrayList<>();
        List<PricedVehicle> vehicles = new ArrayList<>();
        List<Line> lines = new ArrayList<>();
        BigDecimal load = BigDecimal.ZERO;
        long total = 0;
        LocalDate today = route.operationDate();
        for (PassengerInput item : input.passengers()) {
            if (item == null || !validText(item.name(), 50) || item.birthDate() == null
                    || item.birthDate().isAfter(today) || item.passengerType() == null
                    || !PASSENGER_WEIGHTS.containsKey(item.passengerType()) || item.fareId() == null) {
                throw invalidRequest();
            }
            BigDecimal weight = PASSENGER_WEIGHTS.get(item.passengerType());
            long amount = fare(route, item.fareId(), "PASSENGER", item.passengerType(), lockVoyage);
            load = load.add(weight);
            total = addAmount(total, amount);
            passengers.add(new PricedPassenger(item, weight, amount));
            lines.add(new Line(item.passengerType(), item.fareId(), amount));
        }
        var plates = new HashSet<String>();
        var drivers = new HashSet<Integer>();
        for (VehicleInput item : input.vehicles()) {
            if (item == null || item.registeredVehicleId() != null || !validText(item.plateNumber(), 30)
                    || item.driverPassengerIndex() == null || item.driverPassengerIndex() < 0
                    || item.driverPassengerIndex() >= passengers.size() || !drivers.add(item.driverPassengerIndex())
                    || item.vehicleModelId() == null || item.fareId() == null || item.declaredWeightKg() == null
                    || item.declaredWeightKg().signum() <= 0 || item.declaredWeightKg().stripTrailingZeros().scale() > 3) {
                throw invalidRequest();
            }
            String plate = item.plateNumber().replaceAll("[\\s-]", "").toUpperCase(java.util.Locale.ROOT);
            if (!validText(plate, 20) || !plates.add(plate)) {
                throw invalidRequest();
            }
            VehicleModel model = model(item.vehicleModelId(), lockVoyage);
            BigDecimal weight = item.declaredWeightKg();
            if (weight.compareTo(model.curb()) < 0
                    || (model.maxWeight() != null && weight.compareTo(model.maxWeight()) > 0)) {
                throw invalidRequest();
            }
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
        return new Priced(new Quote(input.voyageId(), input.boardingStopId(), input.disembarkingStopId(), total, lines),
                route.boardOrder(), route.leaveOrder(), route.deadline(), passengers, vehicles);
    }

    private Route route(Booking input, boolean lockVoyage) {
        // 예약 생성 시 운항 행을 잠근 뒤 기항지, 운임, 구간별 점유량을 읽는다.
        if (lockVoyage) {
            jdbc.query("SELECT id FROM public.voyages WHERE id = ? FOR UPDATE", (row, i) -> row.getLong(1),
                    input.voyageId()).stream().findFirst().orElseThrow(GuestVerificationException::notFound);
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT FROM public.voyages WHERE id=?)",
                Boolean.class, input.voyageId()))) {
            throw notFound();
        }
        Route route = jdbc.query("""
                SELECT b.stop_order AS board_order, a.stop_order AS leave_order,
                       b.port_id AS board_port, a.port_id AS leave_port,
                       LEAST(b.reservation_deadline_at, b.scheduled_departure_at) AS deadline,
                       v.operation_date, s.max_passengers, s.max_vehicles, s.max_vehicle_weight_kg, s.max_total_load_kg,
                       (s.status = 'ACTIVE' AND v.status IN ('SCHEDULED','BOARDING','DELAYED')
                         AND b.boarding_allowed AND a.alighting_allowed
                         AND b.status <> 'CANCELLED' AND a.status <> 'CANCELLED'
                         AND b.actual_departure_at IS NULL
                         AND LEAST(b.reservation_deadline_at, b.scheduled_departure_at) > clock_timestamp()) AS bookable
                FROM public.voyages v JOIN public.vessels s ON s.id = v.vessel_id
                JOIN public.voyage_stops b ON b.voyage_id = v.id AND b.id = ?
                JOIN public.voyage_stops a ON a.voyage_id = v.id AND a.id = ?
                WHERE v.id = ? AND b.stop_order < a.stop_order
                """, (r, i) -> new Route(r.getInt("board_order"), r.getInt("leave_order"), r.getLong("board_port"),
                r.getLong("leave_port"), r.getObject("deadline", OffsetDateTime.class),
                r.getObject("operation_date", LocalDate.class), r.getInt("max_passengers"), r.getInt("max_vehicles"),
                r.getBigDecimal("max_vehicle_weight_kg"), r.getBigDecimal("max_total_load_kg"),
                r.getBoolean("bookable")), input.boardingStopId(), input.disembarkingStopId(), input.voyageId())
                .stream().findFirst().orElseThrow(() ->
                        error(HttpStatus.BAD_REQUEST, "INVALID_STOP_PAIR", "Invalid boarding and disembarking stops."));
        if (!route.bookable()) {
            throw conflict("RESERVATION_CLOSED", "Boarding reservations are closed.");
        }
        return route;
    }

    private void capacity(long voyageId, Route route, int passengers, int vehicles, BigDecimal load,
                          HashSet<String> plates) {
        List<Usage> segments = jdbc.query("""
                WITH active AS (
                    SELECT r.* FROM public.reservations r WHERE r.voyage_id = ?
                      AND r.boarding_stop_order < ? AND r.alighting_stop_order > ?
                      AND (r.status IN ('CONFIRMED','PARTIALLY_CANCELLED','COMPLETED')
                        OR (r.status = 'PENDING' AND (r.expires_at > clock_timestamp()
                          OR EXISTS (SELECT FROM public.payments pay WHERE pay.reservation_id = r.id
                                     AND pay.status = 'PENDING' AND pay.payment_key IS NOT NULL))))
                ), items AS (
                    SELECT r.boarding_stop_order, r.alighting_stop_order, 1 AS passengers, 0 AS vehicles,
                           p.estimated_weight_kg AS weight, NULL::text AS plate
                    FROM active r JOIN public.passengers p ON p.reservation_id = r.id
                    WHERE p.status NOT IN ('CANCELLED','NO_SHOW')
                    UNION ALL
                    SELECT r.boarding_stop_order, r.alighting_stop_order, 0, 1,
                           COALESCE(rv.actual_weight_kg, rv.weight_kg), rv.plate_number
                    FROM active r JOIN public.reservation_vehicles rv ON rv.reservation_id = r.id
                    WHERE rv.status NOT IN ('CANCELLED','NO_SHOW')
                )
                SELECT s.status, COALESCE(sum(i.passengers),0) AS passengers, COALESCE(sum(i.vehicles),0) AS vehicles,
                       COALESCE(sum(i.weight),0) AS weight, array_agg(i.plate) AS plates
                FROM public.voyage_segments s LEFT JOIN items i
                  ON s.segment_order >= i.boarding_stop_order AND s.segment_order < i.alighting_stop_order
                WHERE s.voyage_id = ? AND s.segment_order >= ? AND s.segment_order < ?
                GROUP BY s.segment_order, s.status
                """, (r, i) -> new Usage(r.getString("status"), r.getLong("passengers"), r.getLong("vehicles"),
                r.getBigDecimal("weight"), (String[]) r.getArray("plates").getArray()), voyageId,
                route.leaveOrder(), route.boardOrder(), voyageId, route.boardOrder(), route.leaveOrder());
        if (segments.size() != route.leaveOrder() - route.boardOrder()
                || segments.stream().anyMatch(segment -> !segment.status().equals("OPEN"))) {
            throw conflict("RESERVATION_CLOSED", "An itinerary segment is unavailable.");
        }
        for (Usage usage : segments) {
            if (usage.passengers() + passengers > route.maxPassengers()
                    || usage.vehicles() + vehicles > route.maxVehicles()
                    || usage.weight().add(load).compareTo(route.maxWeight()) > 0) {
                throw conflict("CAPACITY_EXCEEDED", "An itinerary segment has insufficient capacity.");
            }
            for (String plate : usage.plates()) {
                if (plates.contains(plate)) {
                    throw conflict("VEHICLE_ALREADY_RESERVED", "The vehicle already has an overlapping reservation.");
                }
            }
        }
    }

    private long fare(Route route, long id, String type, String category, boolean lock) {
        return jdbc.query("""
                SELECT amount FROM public.fares
                WHERE id = ? AND departure_port_id = ? AND arrival_port_id = ?
                    AND fare_type = ? AND category = ? AND status = 'ACTIVE'
                """ + (lock ? " FOR SHARE" : ""), (r, i) -> r.getLong(1), id, route.boardPort(), route.leavePort(), type, category)
                .stream().findFirst().orElseThrow(() -> conflict("FARE_CHANGED", "The selected fare is unavailable."));
    }

    private VehicleModel model(long id, boolean lock) {
        return jdbc.query("""
                SELECT vehicle_type, length_mm, width_mm, height_mm, curb_weight_kg, max_weight_kg
                FROM public.vehicle_models WHERE id = ?
                """ + (lock ? " FOR SHARE" : ""), (r, i) -> new VehicleModel(r.getString(1), r.getInt(2), r.getInt(3), r.getInt(4),
                r.getBigDecimal(5), r.getBigDecimal(6)), id).stream().findFirst().orElseThrow(GuestVerificationException::notFound);
    }

    private Detail detail(long id) {
        Booked b = booked(id, false);
        return new Detail(b.id(), b.number(), b.voyageId(), b.boardingStopId(), b.disembarkingStopId(),
                b.amount(), b.status(), b.expiresAt(), passengers(id), vehicles(id), jdbc.query("""
                        SELECT p.id, p.reservation_id, p.order_number, p.amount, p.status, p.paid_at
                        FROM public.payments p WHERE p.reservation_id = ? ORDER BY p.id
                        """, (r, i) -> new PaymentView(r.getLong(1), r.getLong(2), r.getString(3),
                        r.getLong(4), r.getString(5), r.getObject(6, OffsetDateTime.class), b.status()), id));
    }

    private Booked booked(long id, boolean lock) {
        return jdbc.query("""
                SELECT r.id, r.reservation_number, r.voyage_id, r.boarding_stop_id, r.alighting_stop_id, r.total_amount,
                       CASE WHEN r.status = 'PENDING' AND r.expires_at <= clock_timestamp()
                         AND NOT EXISTS (SELECT FROM public.payments pay WHERE pay.reservation_id=r.id
                              AND pay.status='PENDING' AND pay.payment_key IS NOT NULL)
                         THEN 'EXPIRED' ELSE r.status END AS status,
                       r.expires_at, b.scheduled_departure_at, b.actual_departure_at
                FROM public.reservations r JOIN public.voyage_stops b ON b.id=r.boarding_stop_id
                WHERE r.id = ? AND r.booker_type = 'GUEST'
                """ + (lock ? " FOR UPDATE OF r" : ""), (r, i) -> new Booked(r.getLong(1), r.getString(2),
                r.getLong(3), r.getLong(4), r.getLong(5), r.getLong(6), r.getString(7),
                r.getObject(8, OffsetDateTime.class), r.getObject(9, OffsetDateTime.class),
                r.getObject(10, OffsetDateTime.class)), id).stream().findFirst().orElseThrow(GuestVerificationException::notFound);
    }

    private List<Passenger> passengers(long id) {
        return jdbc.query("""
                SELECT id, name, ticket_number, fare_id, fare_amount FROM public.passengers
                WHERE reservation_id = ? ORDER BY id
                """, (r, i) -> new Passenger(r.getLong(1), r.getString(2), r.getString(3),
                r.getLong(4), r.getLong(5)), id);
    }

    private List<Vehicle> vehicles(long id) {
        return jdbc.query("""
                SELECT id, vehicle_id, driver_passenger_id, plate_number, fare_id, fare_amount, weight_kg,
                       actual_weight_kg, status FROM public.reservation_vehicles WHERE reservation_id = ? ORDER BY id
                """, (r, i) -> new Vehicle(r.getLong(1), r.getObject(2, Long.class), r.getLong(3), r.getString(4),
                r.getLong(5), r.getLong(6), r.getBigDecimal(7), r.getBigDecimal(8), r.getString(9)), id);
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

    public record Booked(long id, String number, long voyageId, long boardingStopId, long disembarkingStopId,
                  long amount, String status, OffsetDateTime expiresAt, OffsetDateTime departureAt,
                  OffsetDateTime actualDepartureAt) {}
    private record Route(int boardOrder, int leaveOrder, long boardPort, long leavePort, OffsetDateTime deadline,
                         LocalDate operationDate, int maxPassengers, int maxVehicles, BigDecimal maxVehicleWeight,
                         BigDecimal maxWeight, boolean bookable) {}
    private record Priced(Quote quote, int boardOrder, int leaveOrder, OffsetDateTime deadline,
                          List<PricedPassenger> passengers, List<PricedVehicle> vehicles) {}
    private record PricedPassenger(PassengerInput input, BigDecimal weight, long amount) {}
    private record PricedVehicle(VehicleInput input, VehicleModel model, String plate, long amount) {}
    private record VehicleModel(String type, int length, int width, int height, BigDecimal curb,
                                BigDecimal maxWeight) {}
    private record Usage(String status, long passengers, long vehicles, BigDecimal weight, String[] plates) {}
}
