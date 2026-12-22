package com.project.rampway.voyages.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.reservations.admin.service.ShipOperationsService;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.voyages.entity.*;
import com.project.rampway.voyages.repository.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

// 현재 기항지와 승하선 진행 상태를 확인해 운항 시작·출항·입항·종료를 순서대로 처리한다.
@Service
@Transactional(readOnly = true)
public class VoyageOperationService {
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final PassengerRepository passengers;
    private final VesselDeckRepository decks;
    private final AdminScopeService scopes;
    private final VehicleEventRepository vehicleEvents;
    private final ShipOperationsService passengerOperations;

    public VoyageOperationService(
            VoyageRepository voyages,
            VoyageStopRepository stops,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            PassengerRepository passengers,
            VesselDeckRepository decks,
            AdminScopeService scopes,
            VehicleEventRepository vehicleEvents,
            ShipOperationsService passengerOperations) {
        this.voyages = voyages;
        this.stops = stops;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.passengers = passengers;
        this.decks = decks;
        this.scopes = scopes;
        this.vehicleEvents = vehicleEvents;
        this.passengerOperations = passengerOperations;
    }

    public enum Action {
        START,
        DEPART,
        ARRIVE,
        OPEN_BOARDING,
        FINISH
    }

    // 담당 선박 운항의 현재·다음 기항지와 적재 중량·갑판별 면적을 조회한다.
    public VoyageProgress status(long actor, long id) {
        var voyage = voyages.findById(id).orElseThrow(this::missing);
        scopes.requireVessel(actor, voyage.getVesselId(), false);
        return snapshot(voyage);
    }

    // 운항을 잠가 시작·출항·입항·승선 개방·종료 순서를 검증한다.
    // 출항·종료 전에 필요한 승하선 완료 여부를 검사한다.
    @Transactional
    public VoyageProgress transition(long actor, long id, long stopId, Action action) {
        var voyage = voyages.findByIdForUpdate(id).orElseThrow(this::missing);
        scopes.requireVessel(actor, voyage.getVesselId(), false);
        var itinerary = stops.findByVoyageIdOrderByStopOrder(id);
        if (itinerary.size() < 2) throw conflict();
        var target =
                itinerary.stream()
                        .filter(s -> s.getId() == stopId)
                        .findFirst()
                        .orElseThrow(this::missing);
        var current = itinerary.stream().filter(this::alongside).findFirst().orElse(null);
        var next =
                itinerary.stream()
                        .filter(
                                s ->
                                        s.getActualArrivalAt() == null
                                                && !"CANCELLED".equals(s.getStatus()))
                        .findFirst()
                        .orElse(null);
        var first = itinerary.getFirst();
        var last = itinerary.getLast();
        Instant now = Instant.now().truncatedTo(MICROS);
        switch (action) {
            case START -> {
                require(
                        "SCHEDULED".equals(voyage.getStatus())
                                && first == target
                                && next == target);
                target.setActualArrivalAt(now);
                target.setStatus("BOARDING");
                voyage.setStatus("BOARDING");
            }
            case DEPART -> {
                require(current == target && last != target);
                require(target.getRampClosedAt() != null);
                requireNoPendingVehicles(id, stopId);
                var boarding = reservations.findByVoyageId(id).stream()
                        .filter(r -> r.getBoardingStopId() == stopId)
                        .map(r -> r.getId()).collect(java.util.stream.Collectors.toSet());
                require(vehicles.findByVoyageId(id).stream().noneMatch(v ->
                        boarding.contains(v.getReservationId()) && "CHECKED_IN".equals(v.getStatus())));
                requireDisembarked(id, stopId);
                target.setActualDepartureAt(now);
                target.setStatus("DEPARTED");
                voyage.setStatus("SAILING");
                if (voyage.getActualDepartureAt() == null) voyage.setActualDepartureAt(now);
            }
            case ARRIVE -> {
                require("SAILING".equals(voyage.getStatus()) && current == null && next == target);
                target.setActualArrivalAt(now);
                target.setStatus("ARRIVED");
                voyage.setStatus("BOARDING");
            }
            case OPEN_BOARDING -> {
                require(
                        current == target
                                && "ARRIVED".equals(target.getStatus())
                                && Boolean.TRUE.equals(target.getBoardingAllowed()));
                requireDisembarked(id, stopId);
                target.setStatus("BOARDING");
                passengerOperations.processStopPassengers(actor, id, stopId, true);
            }
            case FINISH -> {
                require(current == target && target == last);
                requireNoPendingVehicles(id, stopId);
                requireDisembarked(id, stopId);
                require(
                        vehicles.findByVoyageId(id).stream()
                                .noneMatch(v -> "LOADED".equals(v.getStatus())));
                require(
                        passengers.findForVoyage(id).stream()
                                .noneMatch(p -> "BOARDED".equals(p.getStatus())));
                target.setStatus("COMPLETED");
                voyage.setStatus("COMPLETED");
                voyage.setActualArrivalAt(target.getActualArrivalAt());
            }
        }
        return snapshot(voyage);
    }

    private boolean alongside(VoyageStop stop) {
        return stop.getActualArrivalAt() != null
                && stop.getActualDepartureAt() == null
                && !"COMPLETED".equals(stop.getStatus());
    }

    private void requireNoPendingVehicles(long voyage, long stop) {
        var blockers = pendingVehicles(voyage, stop);
        if (!blockers.isEmpty()) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "DEPARTURE_VEHICLES_PENDING",
                    "승하선 미처리 차량이 있습니다. " + blockers.stream()
                            .map(v -> v.plateNumber() + " (" + v.id() + ", " + v.status() + ")")
                            .collect(java.util.stream.Collectors.joining(", ")),
                    Map.of("pendingVehicles", blockers));
        }
    }

    // 현재 기항지의 미처리 차량과 실제 선적 이벤트를 함께 조회한다.
    private List<PendingVehicle> pendingVehicles(long voyage, long stop) {
        var bookings = reservations.findByVoyageId(voyage).stream()
                .collect(java.util.stream.Collectors.toMap(r -> r.getId(), r -> r));
        var loadedEvents = vehicleEvents.findByVoyageId(voyage).stream()
                .filter(e -> "LOAD".equals(e.getEventType()))
                .map(e -> e.getReservationVehicleId()).collect(java.util.stream.Collectors.toSet());
        return vehicles.findByVoyageId(voyage).stream().flatMap(v -> {
            var booking = bookings.get(v.getReservationId());
            if (booking == null) return java.util.stream.Stream.<PendingVehicle>empty();
            boolean loading = "CHECKED_IN".equals(v.getStatus()) && java.util.Objects.equals(booking.getBoardingStopId(), stop);
            boolean unloading = "LOADED".equals(v.getStatus()) && java.util.Objects.equals(booking.getAlightingStopId(), stop);
            if (!loading && !unloading) return java.util.stream.Stream.<PendingVehicle>empty();
            boolean hasLoad = loadedEvents.contains(v.getId());
            boolean hasPosition = v.getLoadedAt() != null || v.getActualPosition() != null;
            String reason = !loading ? "NOT_BOARDING" : hasLoad ? "LOAD_EVENT_EXISTS"
                    : hasPosition ? "LOAD_POSITION_OR_TIME_EXISTS" : null;
            return java.util.stream.Stream.of(new PendingVehicle(v.getId(), v.getPlateNumber(), v.getStatus(),
                    hasLoad, reason == null, loading ? "LOAD" : "UNLOAD", reason));
        }).toList();
    }

    // 현재 기항지에서 내려야 할 승객·차량이 선박에 남아 있으면 출항 처리를 막는다.
    private void requireDisembarked(long voyage, long stop) {
        var departing =
                reservations.findByVoyageId(voyage).stream()
                        .filter(r -> r.getAlightingStopId() == stop)
                        .map(r -> r.getId())
                        .collect(java.util.stream.Collectors.toSet());
        require(
                vehicles.findByVoyageId(voyage).stream()
                        .noneMatch(
                                v ->
                                        departing.contains(v.getReservationId())
                                                && "LOADED".equals(v.getStatus())));
        require(
                passengers.findForVoyage(voyage).stream()
                        .noneMatch(
                                p ->
                                        departing.contains(p.getReservationId())
                                                && "BOARDED".equals(p.getStatus())));
    }

    private VoyageProgress snapshot(Voyage voyage) {
        var itinerary = stops.findByVoyageIdOrderByStopOrder(voyage.getId());
        var current =
                itinerary.stream()
                        .filter(this::alongside)
                        .findFirst()
                        .map(this::stopView)
                        .orElse(null);
        var next =
                itinerary.stream()
                        .filter(
                                s ->
                                        s.getActualArrivalAt() == null
                                                && !"CANCELLED".equals(s.getStatus()))
                        .findFirst()
                        .map(this::stopView)
                        .orElse(null);
        var loaded =
                vehicles.findByVoyageId(voyage.getId()).stream()
                        .filter(v -> "LOADED".equals(v.getStatus()))
                        .toList();
        var weight =
                loaded.stream()
                        .map(
                                v ->
                                        v.getActualWeightKg() == null
                                                ? BigDecimal.ZERO
                                                : v.getActualWeightKg())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        var load =
                new LoadSummary(
                        loaded.size(),
                        weight,
                        loaded.stream().filter(v -> v.getActualPosition() != null).count());
        var deckViews =
                decks.findByVesselId(voyage.getVesselId()).stream()
                        .map(
                                d -> {
                                    var onDeck =
                                            loaded.stream()
                                                    .filter(
                                                            v ->
                                                                    v.getActualPosition() != null
                                                                            && v.getActualPosition()
                                                                                            .path(
                                                                                                    "deckId")
                                                                                            .asLong()
                                                                                    == d.getId())
                                                    .toList();
                                    return new DeckLoad(
                                            d.getId(),
                                            d.getDeckName(),
                                            (long) d.getLengthMm() * d.getWidthMm(),
                                            onDeck.size(),
                                            onDeck.stream()
                                                    .mapToLong(
                                                            v ->
                                                                    (long) v.getLengthMm()
                                                                            * v.getWidthMm())
                                                    .sum());
                                })
                        .toList();
        return new VoyageProgress(
                voyage.getId(), voyage.getStatus(), current, next, load, deckViews,
                current == null ? List.of() : pendingVehicles(voyage.getId(), current.id()));
    }

    private StopProgress stopView(VoyageStop s) {
        return new StopProgress(
                s.getId(),
                s.getPortId(),
                s.getStopOrder(),
                s.getStatus(),
                Boolean.TRUE.equals(s.getBoardingAllowed()),
                s.getActualArrivalAt() != null,
                s.getActualDepartureAt() != null);
    }

    private void require(boolean condition) {
        if (!condition) throw conflict();
    }

    private AdminRequestException conflict() {
        return new AdminRequestException(
                HttpStatus.CONFLICT, "INVALID_VOYAGE_TRANSITION", "현재 기항지와 미처리 승하선 항목을 확인해 주세요.");
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "VOYAGE_NOT_FOUND", "담당 운항편을 찾을 수 없습니다.");
    }

    public record VoyageProgress(
            long voyageId,
            String status,
            StopProgress currentStop,
            StopProgress nextStop,
            LoadSummary load,
            List<DeckLoad> decks, List<PendingVehicle> pendingVehicles) {}

    public record PendingVehicle(long id, String plateNumber, String status, boolean hasLoadEvent,
                                 boolean canMarkNoShow, String action, String noShowBlockReason) {}

    public record DeckLoad(
            long deckId,
            String deckName,
            long nominalAreaMm2,
            long vehicleCount,
            long occupiedFootprintMm2) {}

    public record StopProgress(
            long id,
            long portId,
            int stopOrder,
            String status,
            boolean boardingAllowed,
            boolean arrived,
            boolean departed) {}

    public record LoadSummary(
            long vehicleCount, BigDecimal actualWeightKg, long recordedPositionCount) {}
}
