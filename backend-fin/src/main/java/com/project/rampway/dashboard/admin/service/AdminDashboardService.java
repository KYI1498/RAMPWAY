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
    private final com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository aggregates;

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
            PassengerRepository passengers,
            com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository aggregates) {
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
        this.aggregates = aggregates;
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
                            members.count((r, q, cb) -> cb.and(cb.equal(r.get("role"), AdminRole.VESSEL_MANAGER.toMemberRole()), cb.equal(r.get("status"), "ACTIVE"))),
                            members.count((r, q, cb) -> cb.and(cb.equal(r.get("role"), AdminRole.FIELD_MANAGER.toMemberRole()), cb.equal(r.get("status"), "ACTIVE"))),
                            vessels.count((r, q, cb) -> cb.equal(r.get("status"), "ACTIVE")),
                            ports.count((r, q, cb) -> cb.equal(r.get("status"), "ACTIVE")),
                            voyages.count((r, q, cb) -> cb.equal(r.get("status"), "SCHEDULED")));
            return new DashboardSummary(role, counts, List.of());
        }
        manager(actor);
        return new DashboardSummary(role, null, stopCounts(actor, role));
    }

    // 기존 요약의 기항지 목록은 최대 50건이며 차량 집계는 DB에서 수행한다.
    private List<StopCounts> stopCounts(long actor, AdminRole role) {
        return stopCounts(actor, role, 0, 50);
    }

    private List<StopCounts> stopCounts(long actor, AdminRole role, int page, int size) {
        return aggregates.stopCounts(actor, role == AdminRole.VESSEL_MANAGER, page, size).stream().map(r ->
                new StopCounts(r.voyage(), r.stop(), r.port(), r.number(), r.status(),
                        r.reserved(), r.checked(), r.loaded(), r.unloaded())).toList();
    }

    // 한국 시간의 선택 날짜에 출항하는 담당 기항지의 접수·계근·승선 대기와 미승선 현황을 집계한다.
    public FieldSummary fieldSummary(long actor, LocalDate date, int page, int size) {
        if (scopes.role(actor) != AdminRole.FIELD_MANAGER) throw forbidden();
        LocalDate day = date == null ? LocalDate.now(KOREA) : date;
        var totals = aggregates.fieldTotals(actor, day);
        var rows = aggregates.fieldRows(actor, day, page, size).stream().map(r -> new FieldStop(
                r.voyageId(), r.stopId(), r.portName(), r.voyageNumber(), r.status(), time(r.departure()),
                time(r.actualDeparture()), r.reserved(), r.checkedIn(), r.loaded(), r.unloaded(), r.verification(),
                r.awaiting(), r.noShow(), r.boarded())).toList();
        return new FieldSummary(AdminRole.FIELD_MANAGER, day, KOREA.getId(),
                new FieldCounts(totals.stops(), totals.reserved(), totals.verification(), totals.awaiting(),
                        totals.noShow(), totals.boarded()), rows, page, size, totals.stops(),
                (int) ((totals.stops() + size - 1) / size),
                aggregates.nearestFieldDate(actor, day).orElse(null));
    }

    // 담당 선박의 날짜별 운항·정원·대기·선적 현황과 다음 출항을 조회한다.
    public VesselSummary vesselSummary(long actor, LocalDate date, int page, int size, String mode) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw forbidden();
        if (!List.of("OPERATIONAL", "DEMO").contains(mode)) {
            throw new com.project.rampway.common.exception.AdminRequestException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_MODE", "조회 모드를 확인해 주세요.");
        }
        var today = LocalDate.now(KOREA);
        var day = date == null ? today : date;
        org.springframework.data.jpa.domain.Specification<com.project.rampway.voyages.entity.Voyage> assigned = (v, q, cb) -> {
            var sub = q.subquery(Long.class);
            var a = sub.from(com.project.rampway.members.entity.VesselAssignment.class);
            sub.select(a.get("vesselId")).where(cb.equal(a.get("memberId"), actor), cb.isNull(a.get("endedAt")));
            return v.get("vesselId").in(sub);
        };
        // 담당 선박 범위 안에서만 운영·시연 항차를 분리해 페이지를 계산한다.
        var modeFilter = com.project.rampway.voyages.service.DemoVoyageGuard.adminMode(mode);
        var selected = voyages.findAll(assigned.and(modeFilter).and((v, q, cb) -> cb.equal(v.get("operationDate"), day)),
                org.springframework.data.domain.PageRequest.of(page, size,
                        org.springframework.data.domain.Sort.by("scheduledDepartureAt", "id")));
        var ids = selected.getContent().stream().map(v -> v.getId()).toList();
        var counts = aggregates.vesselCounts(ids);
        var ships = vessels.findAllById(selected.getContent().stream().map(v -> v.getVesselId()).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(v -> v.getId(), v -> v));
        var schedule = selected.getContent().stream().map(v -> {
            var ship = ships.get(v.getVesselId());
            var c = counts.getOrDefault(v.getId(), new com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository.VesselCounts(0,0,0,0));
            return new VesselVoyage(v.getId(), ship.getId(), ship.getName(), v.getVoyageNumber(), v.getStatus(),
                    time(v.getScheduledDepartureAt()), time(v.getScheduledArrivalAt()), ship.getMaxPassengers(), ship.getMaxVehicles(),
                    c.boarded(), c.waitingPeople(), c.loaded(), c.waitingCars());
        }).toList();
        var next = aggregates.nextDeparture(actor, today).orElse(null);
        NextDeparture departure = next == null ? null : new NextDeparture(next.voyage(), next.stop(), next.vessel(),
                next.number(), next.port(), time(next.departure()));
        long stopTotal = aggregates.stopCount(actor, true);
        return new VesselSummary(AdminRole.VESSEL_MANAGER, null, stopCounts(actor, AdminRole.VESSEL_MANAGER, page, size),
                day, KOREA.getId(), schedule, departure, page, size, selected.getTotalElements(), selected.getTotalPages(),
                stopTotal, (int) ((stopTotal + size - 1) / size));
    }

    // 담당 운항의 승선·대기 승객 또는 선적·대기 차량 목록을 구분해 조회한다.
    public AdminPage<OccupancyItem> vesselOccupancy(
            long actor, long voyage, Occupancy category, int page, int size) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw forbidden();
        scopes.requireVessel(actor, voyages.findById(voyage).orElseThrow().getVesselId(), false);
        var pageable = org.springframework.data.domain.PageRequest.of(page, size,
                org.springframework.data.domain.Sort.by("id"));
        boolean waiting = category == Occupancy.WAITING_PASSENGERS || category == Occupancy.WAITING_VEHICLES;
        // 대기 목록은 아직 출항하지 않은 기항지의 예약만 포함한다.
        org.springframework.data.jpa.domain.Specification<Reservation> openBookings = (r, q, cb) -> {
            if (!waiting) return cb.conjunction();
            var sub = q.subquery(Long.class);
            var s = sub.from(VoyageStop.class);
            sub.select(s.get("id")).where(cb.isNull(s.get("actualDepartureAt")),
                    cb.not(s.get("status").in("DEPARTED", "COMPLETED", "CANCELLED")));
            return r.get("boardingStopId").in(sub);
        };
        var scope = ReservationListSpecs.bookings(voyage, null).and(openBookings);
        // 페이지에 포함된 예약만 추가 조회한다.
        if (category.passenger) {
            org.springframework.data.jpa.domain.Specification<Passenger> spec = (p, q, cb) -> {
                var sub = q.subquery(Long.class);
                var r = sub.from(Reservation.class);
                sub.select(r.get("id")).where(scope.toPredicate(r, q, cb));
                return cb.and(p.get("reservationId").in(sub), cb.equal(p.get("status"), waiting ? "RESERVED" : "BOARDED"));
            };
            var result = passengers.findAll(spec, pageable);
            var bookings = bookingMap(result.getContent().stream().map(Passenger::getReservationId).toList());
            return AdminPage.from(result.map(p -> occupancy(p.getId(), p.getName(), p.getStatus(), bookings.get(p.getReservationId()))));
        }
        org.springframework.data.jpa.domain.Specification<ReservationVehicle> spec = (v, q, cb) -> {
            var sub = q.subquery(Long.class);
            var r = sub.from(Reservation.class);
            sub.select(r.get("id")).where(scope.toPredicate(r, q, cb));
            return cb.and(v.get("reservationId").in(sub), waiting
                    ? v.get("status").in("RESERVED", "CHECKED_IN") : cb.equal(v.get("status"), "LOADED"));
        };
        var result = vehicles.findAll(spec, pageable);
        var bookings = bookingMap(result.getContent().stream().map(ReservationVehicle::getReservationId).toList());
        return AdminPage.from(result.map(v -> occupancy(v.getId(), v.getPlateNumber(), v.getStatus(), bookings.get(v.getReservationId()))));
    }

    private Map<Long, Reservation> bookingMap(List<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return reservations.findAllById(ids).stream().collect(java.util.stream.Collectors.toMap(Reservation::getId, r -> r));
    }

    private OccupancyItem occupancy(long id, String label, String status, Reservation r) {
        return new OccupancyItem(id, label, status, r.getId(), r.getReservationNumber(), r.getBoardingStopId(), r.getAlightingStopId());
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
            List<FieldStop> stops, int page, int size, long totalElements, int totalPages,
            LocalDate nearestAssignedDate) {}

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
            NextDeparture nextDeparture, int page, int size, long totalElements, int totalPages,
            long stopTotalElements, int stopTotalPages) {}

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
