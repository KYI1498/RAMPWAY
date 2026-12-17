package com.project.rampway.dashboard.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.repository.*;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.reservations.entity.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.*;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

// 역할과 담당 배정에 맞는 현장·선박 집계를 계산하고 승객·차량 상세 목록을 제공한다.
@Service
@Transactional(
        readOnly = true,
        isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
public class AdminDashboardService {
    private static final ZoneId KOREA = ZoneId.of("Asia/Seoul");
    private final AdminScopeService scopes;
    private final MemberRepository members;
    private final VesselAssignmentRepository vesselAssignments;
    private final StopAssignmentRepository stopAssignments;
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VesselRepository vessels;
    private final PortRepository ports;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final PassengerRepository passengers;

    public AdminDashboardService(
            AdminScopeService scopes,
            MemberRepository members,
            VesselAssignmentRepository vesselAssignments,
            StopAssignmentRepository stopAssignments,
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VesselRepository vessels,
            PortRepository ports,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            PassengerRepository passengers) {
        this.scopes = scopes;
        this.members = members;
        this.vesselAssignments = vesselAssignments;
        this.stopAssignments = stopAssignments;
        this.voyages = voyages;
        this.stops = stops;
        this.vessels = vessels;
        this.ports = ports;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.passengers = passengers;
    }

    // 최고 관리자는 시스템 집계를, 현장·선박 관리자는 활성 담당 범위 집계를 조회한다.
    public DashboardSummary summary(long actor) {
        var role = scopes.role(actor);
        if (role == AdminRole.SUPER_ADMIN) {
            var counts =
                    new SystemCounts(
                            members.countByStatus("ACTIVE"),
                            vesselAssignments.countByEndedAtIsNull(),
                            stopAssignments.countByEndedAtIsNull(),
                            voyages.count(
                                    (r, q, cb) ->
                                            r.get("status")
                                                    .in(List.of("BOARDING", "SAILING", "DELAYED"))),
                            members.findByRoleAndStatus(AdminRole.VESSEL_MANAGER.toMemberRole(), "ACTIVE").size(),
                            members.findByRoleAndStatus(AdminRole.FIELD_MANAGER.toMemberRole(), "ACTIVE").size(),
                            vessels.count((r, q, cb) -> cb.equal(r.get("status"), "ACTIVE")),
                            ports.count((r, q, cb) -> cb.equal(r.get("status"), "ACTIVE")),
                            voyages.count((r, q, cb) -> cb.equal(r.get("status"), "SCHEDULED")));
            return new DashboardSummary(role, counts, List.of());
        }
        manager(actor);
        return new DashboardSummary(role, null, stopCounts(actor, role));
    }

    private List<VoyageStop> assigned(long actor, AdminRole role) {
        if (role == AdminRole.FIELD_MANAGER) {
            var ids =
                    stopAssignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                            .map(a -> a.getVoyageStopId())
                            .toList();
            return stops.findAllById(ids);
        }
        var ids =
                vesselAssignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                        .map(a -> a.getVesselId())
                        .toList();
        var voyageIds =
                voyages.findAll((r, q, cb) -> r.get("vesselId").in(ids)).stream()
                        .map(v -> v.getId())
                        .toList();
        return stops.findAll((r, q, cb) -> r.get("voyageId").in(voyageIds));
    }

    private List<Reservation> bookings(long voyage) {
        return reservations.findByVoyageId(voyage).stream()
                .filter(
                        r ->
                                List.of("CONFIRMED", "PARTIALLY_CANCELLED", "COMPLETED")
                                        .contains(r.getStatus()))
                .toList();
    }

    private List<ReservationVehicle> cars(List<Reservation> bookings) {
        return bookings.stream()
                .flatMap(r -> vehicles.findByReservationId(r.getId()).stream())
                .toList();
    }

    private List<Passenger> people(List<Reservation> bookings) {
        return bookings.stream()
                .flatMap(r -> passengers.findByReservationId(r.getId()).stream())
                .toList();
    }

    private long carCount(List<ReservationVehicle> rows, String status) {
        return rows.stream().filter(v -> status.equals(v.getStatus())).count();
    }

    private List<StopCounts> stopCounts(long actor, AdminRole role) {
        return assigned(actor, role).stream()
                .filter(
                        s ->
                                !List.of("COMPLETED", "CANCELLED")
                                        .contains(
                                                voyages.findById(s.getVoyageId())
                                                        .orElseThrow()
                                                        .getStatus()))
                .sorted(
                        Comparator.comparing(
                                        (VoyageStop s) ->
                                                voyages.findById(s.getVoyageId())
                                                        .orElseThrow()
                                                        .getOperationDate())
                                .thenComparing(VoyageStop::getVoyageId)
                                .thenComparing(VoyageStop::getStopOrder))
                .limit(50)
                .map(
                        s -> {
                            var v = voyages.findById(s.getVoyageId()).orElseThrow();
                            var rows =
                                    cars(
                                            bookings(v.getId()).stream()
                                                    .filter(
                                                            r ->
                                                                    r.getBoardingStopId()
                                                                                    .equals(
                                                                                            s
                                                                                                    .getId())
                                                                            || r.getAlightingStopId()
                                                                                    .equals(
                                                                                            s
                                                                                                    .getId()))
                                                    .toList());
                            return new StopCounts(
                                    v.getId(),
                                    s.getId(),
                                    ports.findById(s.getPortId()).orElseThrow().getName(),
                                    v.getVoyageNumber(),
                                    s.getStatus(),
                                    carCount(rows, "RESERVED"),
                                    carCount(rows, "CHECKED_IN"),
                                    carCount(rows, "LOADED"),
                                    carCount(rows, "UNLOADED"));
                        })
                .toList();
    }

    // 한국 시간의 선택 날짜에 출항하는 담당 기항지의 접수·계근·승선 대기와 미승선 현황을 집계한다.
    public FieldSummary fieldSummary(long actor, LocalDate date) {
        if (scopes.role(actor) != AdminRole.FIELD_MANAGER) throw forbidden();
        LocalDate day = date == null ? LocalDate.now(KOREA) : date;
        var start = day.atStartOfDay(KOREA).toInstant();
        var end = day.plusDays(1).atStartOfDay(KOREA).toInstant();
        var rows =
                assigned(actor, AdminRole.FIELD_MANAGER).stream()
                        .filter(
                                s ->
                                        Boolean.TRUE.equals(s.getBoardingAllowed())
                                                && s.getScheduledDepartureAt() != null
                                                && !s.getScheduledDepartureAt().isBefore(start)
                                                && s.getScheduledDepartureAt().isBefore(end)
                                                && !"CANCELLED".equals(s.getStatus())
                                                && !"CANCELLED"
                                                        .equals(
                                                                voyages.findById(s.getVoyageId())
                                                                        .orElseThrow()
                                                                        .getStatus()))
                        .sorted(
                                Comparator.comparing(VoyageStop::getScheduledDepartureAt)
                                        .thenComparing(VoyageStop::getId))
                        .map(
                                s -> {
                                    var v = voyages.findById(s.getVoyageId()).orElseThrow();
                                    var b =
                                            bookings(v.getId()).stream()
                                                    .filter(
                                                            r ->
                                                                    r.getBoardingStopId()
                                                                            .equals(s.getId()))
                                                    .toList();
                                    var cars = cars(b);
                                    var people = people(b);
                                    boolean left =
                                            s.getActualDepartureAt() != null
                                                    || List.of("DEPARTED", "COMPLETED")
                                                            .contains(s.getStatus());
                                    return new FieldStop(
                                            v.getId(),
                                            s.getId(),
                                            ports.findById(s.getPortId()).orElseThrow().getName(),
                                            v.getVoyageNumber(),
                                            s.getStatus(),
                                            time(s.getScheduledDepartureAt()),
                                            time(s.getActualDepartureAt()),
                                            carCount(cars, "RESERVED"),
                                            carCount(cars, "CHECKED_IN"),
                                            carCount(cars, "LOADED"),
                                            carCount(cars, "UNLOADED"),
                                            cars.stream()
                                                    .filter(
                                                            c ->
                                                                    "CHECKED_IN"
                                                                                    .equals(
                                                                                            c
                                                                                                    .getStatus())
                                                                            && c.getActualWeightKg()
                                                                                    == null)
                                                    .count(),
                                            people.stream()
                                                    .filter(
                                                            p ->
                                                                    "RESERVED".equals(p.getStatus())
                                                                            && !left)
                                                    .count(),
                                            people.stream()
                                                    .filter(
                                                            p ->
                                                                    "NO_SHOW".equals(p.getStatus())
                                                                            || "RESERVED"
                                                                                            .equals(
                                                                                                    p
                                                                                                            .getStatus())
                                                                                    && left)
                                                    .count(),
                                            people.stream()
                                                    .filter(
                                                            p ->
                                                                    List.of("BOARDED", "ALIGHTED")
                                                                            .contains(
                                                                                    p.getStatus()))
                                                    .count());
                                })
                        .toList();
        return new FieldSummary(
                AdminRole.FIELD_MANAGER,
                day,
                KOREA.getId(),
                new FieldCounts(
                        rows.size(),
                        rows.stream().mapToLong(FieldStop::reserved).sum(),
                        rows.stream().mapToLong(FieldStop::vehicleVerificationPending).sum(),
                        rows.stream().mapToLong(FieldStop::awaitingBoarding).sum(),
                        rows.stream().mapToLong(FieldStop::noShow).sum(),
                        rows.stream().mapToLong(FieldStop::boarded).sum()),
                rows);
    }

    // 담당 선박의 날짜별 운항·정원·대기·선적 현황과 다음 출항을 조회한다.
    public VesselSummary vesselSummary(long actor, LocalDate date) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw forbidden();
        var today = LocalDate.now(KOREA);
        var day = date == null ? today : date;
        var vesselIds =
                vesselAssignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                        .map(a -> a.getVesselId())
                        .toList();
        var schedule =
                voyages
                        .findAll(
                                (r, q, cb) ->
                                        cb.and(
                                                r.get("vesselId").in(vesselIds),
                                                cb.equal(r.get("operationDate"), day)))
                        .stream()
                        .sorted(Comparator.comparing(v -> v.getScheduledDepartureAt()))
                        .map(
                                v -> {
                                    var ship = vessels.findById(v.getVesselId()).orElseThrow();
                                    var b = bookings(v.getId());
                                    var cars = cars(b);
                                    var people = people(b);
                                    long waitingPeople =
                                            b.stream()
                                                    .filter(
                                                            r ->
                                                                    open(
                                                                            stops.findById(
                                                                                            r
                                                                                                    .getBoardingStopId())
                                                                                    .orElseThrow()))
                                                    .flatMap(
                                                            r ->
                                                                    passengers
                                                                            .findByReservationId(
                                                                                    r.getId())
                                                                            .stream())
                                                    .filter(p -> "RESERVED".equals(p.getStatus()))
                                                    .count();
                                    long waitingCars =
                                            b.stream()
                                                    .filter(
                                                            r ->
                                                                    open(
                                                                            stops.findById(
                                                                                            r
                                                                                                    .getBoardingStopId())
                                                                                    .orElseThrow()))
                                                    .flatMap(
                                                            r ->
                                                                    vehicles
                                                                            .findByReservationId(
                                                                                    r.getId())
                                                                            .stream())
                                                    .filter(
                                                            c ->
                                                                    List.of(
                                                                                    "RESERVED",
                                                                                    "CHECKED_IN")
                                                                            .contains(
                                                                                    c.getStatus()))
                                                    .count();
                                    return new VesselVoyage(
                                            v.getId(),
                                            ship.getId(),
                                            ship.getName(),
                                            v.getVoyageNumber(),
                                            v.getStatus(),
                                            time(v.getScheduledDepartureAt()),
                                            time(v.getScheduledArrivalAt()),
                                            ship.getMaxPassengers(),
                                            ship.getMaxVehicles(),
                                            people.stream()
                                                    .filter(p -> "BOARDED".equals(p.getStatus()))
                                                    .count(),
                                            waitingPeople,
                                            carCount(cars, "LOADED"),
                                            waitingCars);
                                })
                        .toList();
        var next =
                assigned(actor, AdminRole.VESSEL_MANAGER).stream()
                        .filter(
                                s ->
                                        open(s)
                                                && s.getScheduledDepartureAt() != null
                                                && !s.getScheduledDepartureAt()
                                                        .isBefore(
                                                                today.atStartOfDay(KOREA)
                                                                        .toInstant())
                                                && !List.of("COMPLETED", "CANCELLED")
                                                        .contains(
                                                                voyages.findById(s.getVoyageId())
                                                                        .orElseThrow()
                                                                        .getStatus()))
                        .min(Comparator.comparing(VoyageStop::getScheduledDepartureAt))
                        .map(
                                s -> {
                                    var v = voyages.findById(s.getVoyageId()).orElseThrow();
                                    return new NextDeparture(
                                            v.getId(),
                                            s.getId(),
                                            v.getVesselId(),
                                            v.getVoyageNumber(),
                                            ports.findById(s.getPortId()).orElseThrow().getName(),
                                            time(s.getScheduledDepartureAt()));
                                })
                        .orElse(null);
        return new VesselSummary(
                AdminRole.VESSEL_MANAGER,
                null,
                stopCounts(actor, AdminRole.VESSEL_MANAGER),
                day,
                KOREA.getId(),
                schedule,
                next);
    }

    // 담당 운항의 승선·대기 승객 또는 선적·대기 차량 목록을 구분해 조회한다.
    public AdminPage<OccupancyItem> vesselOccupancy(
            long actor, long voyage, Occupancy category, int page, int size) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw forbidden();
        scopes.requireVessel(actor, voyages.findById(voyage).orElseThrow().getVesselId(), false);
        var rows = new ArrayList<OccupancyItem>();
        for (var r : bookings(voyage)) {
            boolean open = open(stops.findById(r.getBoardingStopId()).orElseThrow());
            if (category.passenger)
                for (var p : passengers.findByReservationId(r.getId())) {
                    if (category == Occupancy.BOARDED_PASSENGERS
                            ? "BOARDED".equals(p.getStatus())
                            : open && "RESERVED".equals(p.getStatus()))
                        rows.add(
                                new OccupancyItem(
                                        p.getId(),
                                        p.getName(),
                                        p.getStatus(),
                                        r.getId(),
                                        r.getReservationNumber(),
                                        r.getBoardingStopId(),
                                        r.getAlightingStopId()));
                }
            else
                for (var v : vehicles.findByReservationId(r.getId())) {
                    if (category == Occupancy.LOADED_VEHICLES
                            ? "LOADED".equals(v.getStatus())
                            : open && List.of("RESERVED", "CHECKED_IN").contains(v.getStatus()))
                        rows.add(
                                new OccupancyItem(
                                        v.getId(),
                                        v.getPlateNumber(),
                                        v.getStatus(),
                                        r.getId(),
                                        r.getReservationNumber(),
                                        r.getBoardingStopId(),
                                        r.getAlightingStopId()));
                }
        }
        rows.sort(Comparator.comparing(OccupancyItem::id));
        return new AdminPage<>(
                rows.stream().skip((long) page * size).limit(size).toList(),
                page,
                size,
                rows.size(),
                (rows.size() + size - 1) / size);
    }

    private static boolean open(VoyageStop s) {
        return s.getActualDepartureAt() == null
                && !List.of("DEPARTED", "COMPLETED", "CANCELLED").contains(s.getStatus());
    }

    private void manager(long actor) {
        var role = scopes.role(actor);
        if (role != AdminRole.FIELD_MANAGER && role != AdminRole.VESSEL_MANAGER) throw forbidden();
    }

    private static OffsetDateTime time(Instant at) {
        return at == null ? null : at.atOffset(ZoneOffset.UTC);
    }

    private static AdminRequestException forbidden() {
        return new AdminRequestException(
                org.springframework.http.HttpStatus.FORBIDDEN,
                "DASHBOARD_FORBIDDEN",
                "관리자 권한이 필요합니다.");
    }

    public record DashboardSummary(AdminRole role, SystemCounts system, List<StopCounts> stops) {}

    public record SystemCounts(
            long activeMembers,
            long vesselAssignments,
            long stopAssignments,
            long activeVoyages,
            long activeVesselManagers,
            long activeFieldManagers,
            long activeVessels,
            long activePorts,
            long scheduledVoyages) {}

    public record StopCounts(
            long voyageId,
            long voyageStopId,
            String portName,
            String voyageNumber,
            String stopStatus,
            long reserved,
            long checkedIn,
            long loaded,
            long unloaded) {}

    public record FieldSummary(
            AdminRole role,
            LocalDate date,
            String timezone,
            FieldCounts counts,
            List<FieldStop> stops) {}

    public record FieldCounts(
            long departures,
            long checkInPending,
            long vehicleVerificationPending,
            long awaitingBoarding,
            long noShow,
            long boarded) {}

    public record FieldStop(
            long voyageId,
            long voyageStopId,
            String portName,
            String voyageNumber,
            String stopStatus,
            OffsetDateTime scheduledDepartureAt,
            OffsetDateTime actualDepartureAt,
            long reserved,
            long checkedIn,
            long loaded,
            long unloaded,
            long vehicleVerificationPending,
            long awaitingBoarding,
            long noShow,
            long boarded) {}

    public record VesselSummary(
            AdminRole role,
            SystemCounts system,
            List<StopCounts> stops,
            LocalDate date,
            String timezone,
            List<VesselVoyage> voyages,
            NextDeparture nextDeparture) {}

    public record VesselVoyage(
            long voyageId,
            long vesselId,
            String vesselName,
            String voyageNumber,
            String status,
            OffsetDateTime scheduledDepartureAt,
            OffsetDateTime scheduledArrivalAt,
            int passengerCapacity,
            int vehicleCapacity,
            long boardedPassengers,
            long waitingPassengers,
            long loadedVehicles,
            long waitingVehicles) {}

    public record NextDeparture(
            long voyageId,
            long voyageStopId,
            long vesselId,
            String voyageNumber,
            String portName,
            OffsetDateTime scheduledDepartureAt) {}

    public enum Occupancy {
        BOARDED_PASSENGERS(true, ""),
        WAITING_PASSENGERS(true, ""),
        LOADED_VEHICLES(false, ""),
        WAITING_VEHICLES(false, "");

        private final boolean passenger;
        private final String condition;

        Occupancy(boolean passenger, String condition) {
            this.passenger = passenger;
            this.condition = condition;
        }
    }

    public record OccupancyItem(
            long id,
            String nameOrPlateNumber,
            String status,
            long reservationId,
            String reservationNumber,
            long boardingStopId,
            long alightingStopId) {}
}
