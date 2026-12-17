package com.project.rampway.dashboard.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.members.repository.*;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.entity.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.vessels.repository.*;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.*;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

// 담당 운항의 현재·다음 기항지와 예약 채널·선적 중량·갑판 점유 면적을 집계한다.
@Service
@Transactional(readOnly = true)
public class OperationsDashboardQueryService {
    private final AdminScopeService scopes;
    private final VesselAssignmentRepository vesselAssignments;
    private final StopAssignmentRepository stopAssignments;
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VesselRepository vessels;
    private final VesselDeckRepository decks;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final ObjectMapper mapper;

    public OperationsDashboardQueryService(
            AdminScopeService scopes,
            VesselAssignmentRepository vesselAssignments,
            StopAssignmentRepository stopAssignments,
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VesselRepository vessels,
            VesselDeckRepository decks,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            ObjectMapper mapper) {
        this.scopes = scopes;
        this.vesselAssignments = vesselAssignments;
        this.stopAssignments = stopAssignments;
        this.voyages = voyages;
        this.stops = stops;
        this.vessels = vessels;
        this.decks = decks;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.mapper = mapper;
    }

    // 활성 배정으로 운항 범위를 제한해 현재·다음 기항지, 예약 채널, 선적·실측 중량·갑판 점유 면적을 집계한다.
    public AdminPage<JsonNode> list(long actor, LocalDate day, int page, int size) {
        var role = scopes.role(actor);
        var vesselIds =
                vesselAssignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                        .map(a -> a.getVesselId())
                        .toList();
        var stopIds =
                stopAssignments.findByMemberIdAndEndedAtIsNull(actor).stream()
                        .map(a -> a.getVoyageStopId())
                        .toList();
        var voyageIds = stops.findAllById(stopIds).stream().map(s -> s.getVoyageId()).toList();
        var selected =
                voyages.findAll(
                        (r, q, cb) ->
                                cb.and(
                                        day == null
                                                ? cb.conjunction()
                                                : cb.equal(r.get("operationDate"), day),
                                        role == AdminRole.SUPER_ADMIN
                                                ? cb.conjunction()
                                                : role == AdminRole.VESSEL_MANAGER
                                                        ? r.get("vesselId").in(vesselIds)
                                                        : role == AdminRole.FIELD_MANAGER
                                                                ? r.get("id").in(voyageIds)
                                                                : cb.disjunction()),
                        PageRequest.of(
                                page, size, Sort.by(Sort.Direction.DESC, "operationDate", "id")));
        return AdminPage.from(
                selected.map(
                        v -> {
                            var ship = vessels.findById(v.getVesselId()).orElseThrow();
                            var n =
                                    mapper.createObjectNode()
                                            .put("voyageId", v.getId())
                                            .put("voyageNumber", v.getVoyageNumber())
                                            .put("vesselId", ship.getId())
                                            .put("vesselName", ship.getName())
                                            .put("status", v.getStatus())
                                            .put("operationDate", v.getOperationDate().toString());
                            var ordered = stops.findByVoyageIdOrderByStopOrder(v.getId());
                            n.set(
                                    "currentStop",
                                    ordered.stream()
                                            .filter(
                                                    s ->
                                                            s.getActualArrivalAt() != null
                                                                    && s.getActualDepartureAt()
                                                                            == null
                                                                    && !"COMPLETED"
                                                                            .equals(s.getStatus()))
                                            .findFirst()
                                            .map(this::stop)
                                            .orElse(null));
                            n.set(
                                    "nextStop",
                                    ordered.stream()
                                            .filter(
                                                    s ->
                                                            s.getActualArrivalAt() == null
                                                                    && !List.of(
                                                                                    "COMPLETED",
                                                                                    "CANCELLED")
                                                                            .contains(
                                                                                    s.getStatus()))
                                            .findFirst()
                                            .map(this::stop)
                                            .orElse(null));
                            var bookings =
                                    reservations.findByVoyageId(v.getId()).stream()
                                            .filter(
                                                    r ->
                                                            List.of(
                                                                            "CONFIRMED",
                                                                            "PARTIALLY_CANCELLED",
                                                                            "COMPLETED")
                                                                    .contains(r.getStatus()))
                                            .toList();
                            n.putObject("reservations")
                                    .put(
                                            "online",
                                            bookings.stream()
                                                    .filter(
                                                            r ->
                                                                    "ONLINE"
                                                                            .equals(
                                                                                    r
                                                                                            .getBookingChannel()))
                                                    .count())
                                    .put(
                                            "onsite",
                                            bookings.stream()
                                                    .filter(
                                                            r ->
                                                                    "ONSITE"
                                                                            .equals(
                                                                                    r
                                                                                            .getBookingChannel()))
                                                    .count());
                            var cars =
                                    bookings.stream()
                                            .flatMap(
                                                    r ->
                                                            vehicles
                                                                    .findByReservationId(r.getId())
                                                                    .stream())
                                            .toList();
                            n.putObject("vehicles")
                                    .put(
                                            "waiting",
                                            cars.stream()
                                                    .filter(
                                                            c ->
                                                                    List.of(
                                                                                    "RESERVED",
                                                                                    "CHECKED_IN")
                                                                            .contains(
                                                                                    c.getStatus()))
                                                    .count())
                                    .put(
                                            "loaded",
                                            cars.stream()
                                                    .filter(c -> "LOADED".equals(c.getStatus()))
                                                    .count())
                                    .put(
                                            "unloaded",
                                            cars.stream()
                                                    .filter(c -> "UNLOADED".equals(c.getStatus()))
                                                    .count())
                                    .put(
                                            "actualWeightKg",
                                            cars.stream()
                                                    .filter(
                                                            c ->
                                                                    "LOADED".equals(c.getStatus())
                                                                            && c.getActualWeightKg()
                                                                                    != null)
                                                    .map(ReservationVehicle::getActualWeightKg)
                                                    .reduce(BigDecimal.ZERO, BigDecimal::add));
                            var deckRows = n.putArray("decks");
                            decks.findByVesselId(ship.getId()).stream()
                                    .filter(d -> "ACTIVE".equals(d.getStatus()))
                                    .sorted(Comparator.comparing(d -> d.getDeckLevel()))
                                    .forEach(
                                            d -> {
                                                long occupied =
                                                        vehicles.findByVoyageId(v.getId()).stream()
                                                                .filter(
                                                                        c ->
                                                                                "LOADED"
                                                                                                .equals(
                                                                                                        c
                                                                                                                .getStatus())
                                                                                        && c
                                                                                                        .getActualPosition()
                                                                                                != null
                                                                                        && c.getActualPosition()
                                                                                                        .path(
                                                                                                                "deckId")
                                                                                                        .asLong()
                                                                                                == d
                                                                                                        .getId())
                                                                .mapToLong(
                                                                        c ->
                                                                                (long)
                                                                                                c
                                                                                                        .getLengthMm()
                                                                                        * c
                                                                                                .getWidthMm())
                                                                .sum();
                                                deckRows.addObject()
                                                        .put("deckId", d.getId())
                                                        .put(
                                                                "nominalAreaMm2",
                                                                (long) d.getLengthMm()
                                                                        * d.getWidthMm())
                                                        .put("occupiedAreaMm2", occupied);
                                            });
                            return (JsonNode) n;
                        }));
    }

    private JsonNode stop(VoyageStop s) {
        return mapper.createObjectNode()
                .put("voyageStopId", s.getId())
                .put("portId", s.getPortId())
                .put("stopOrder", s.getStopOrder())
                .put("status", s.getStatus());
    }
}
