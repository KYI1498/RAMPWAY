package com.project.rampway.reservations.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.reservations.entity.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;

import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.*;
import java.util.*;

// 담당 선박·기항지에서 승객 승하선과 차량 실제 좌표를 처리하고 작업 이력을 보존한다.
@Service
@Transactional(readOnly = true)
public class ShipOperationsService {
    private final PassengerRepository passengers;
    private final PassengerEventRepository passengerEvents;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicleRows;
    private final VehicleEventRepository vehicleEvents;
    private final VehicleOperationQueries vehicles;
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VesselDeckRepository decks;
    private final AdminScopeService scopes;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public ShipOperationsService(
            PassengerRepository passengers,
            PassengerEventRepository passengerEvents,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicleRows,
            VehicleEventRepository vehicleEvents,
            VehicleOperationQueries vehicles,
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VesselDeckRepository decks,
            AdminScopeService scopes,
            JpaJson json,
            ObjectMapper mapper) {
        this.passengers = passengers;
        this.passengerEvents = passengerEvents;
        this.reservations = reservations;
        this.vehicleRows = vehicleRows;
        this.vehicleEvents = vehicleEvents;
        this.vehicles = vehicles;
        this.voyages = voyages;
        this.stops = stops;
        this.decks = decks;
        this.scopes = scopes;
        this.json = json;
        this.mapper = mapper;
    }

    public enum PassengerQueue {
        ALL,
        AWAITING_BOARDING,
        NO_SHOW,
        BOARDED
    }

    // 담당 기항지의 승객을 승선 대기·미승선·승선 완료 상태로 구분한다.
    public AdminPage<PassengerProgress> passengers(
            long actor, long voyage, long stop, PassengerQueue queue, int page, int size) {
        var role = operator(actor);
        if (!vehicles.canReadStop(actor, voyage, stop, role == AdminRole.VESSEL_MANAGER))
            throw missing();
        var s = stops.findById(stop).orElseThrow();
        boolean departed =
                s.getActualDepartureAt() != null
                        || List.of("DEPARTED", "COMPLETED").contains(s.getStatus());
        var bookings =
                reservations.findByVoyageId(voyage).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED", "COMPLETED")
                                                        .contains(r.getStatus())
                                                && (r.getBoardingStopId() == stop
                                                        || r.getAlightingStopId() == stop))
                        .collect(java.util.stream.Collectors.toMap(Reservation::getId, r -> r));
        var rows =
                passengers.findForVoyage(voyage).stream()
                        .filter(p -> bookings.containsKey(p.getReservationId()))
                        .filter(
                                p -> {
                                    var r = bookings.get(p.getReservationId());
                                    return queue == PassengerQueue.ALL
                                            || r.getBoardingStopId() == stop
                                                    && switch (queue) {
                                                        case AWAITING_BOARDING ->
                                                                "RESERVED".equals(p.getStatus())
                                                                        && !departed;
                                                        case NO_SHOW ->
                                                                "NO_SHOW".equals(p.getStatus())
                                                                        || "RESERVED"
                                                                                        .equals(
                                                                                                p
                                                                                                        .getStatus())
                                                                                && departed;
                                                        case BOARDED ->
                                                                List.of("BOARDED", "ALIGHTED")
                                                                        .contains(p.getStatus());
                                                        default -> true;
                                                    };
                                })
                        .sorted(Comparator.comparing(Passenger::getId))
                        .map(
                                p -> {
                                    var r = bookings.get(p.getReservationId());
                                    return new PassengerProgress(
                                            p.getId(),
                                            r.getId(),
                                            r.getReservationNumber(),
                                            p.getName(),
                                            p.getTicketNumber(),
                                            p.getStatus(),
                                            r.getBoardingStopId(),
                                            r.getAlightingStopId(),
                                            time(p.getBoardedAt()),
                                            time(p.getAlightedAt()));
                                })
                        .toList();
        return page(rows, page, size);
    }

    // 예약 기항지와 실제 입항·승하선 가능 상태를 검사해 승객 상태와 이벤트를 저장한다.
    // 이미 처리한 작업은 재사용한다.
    @Transactional
    public OperationEvent changePassenger(long actor, long id, long stop, boolean boarding) {
        operator(actor);
        var initial = passengers.findById(id).orElseThrow(ShipOperationsService::missing);
        var booking = reservations.findById(initial.getReservationId()).orElseThrow();
        var voyage = voyages.findByIdForUpdate(booking.getVoyageId()).orElseThrow();
        reservations.findByIdForUpdate(booking.getId()).orElseThrow();
        var p = passengers.findByIdForUpdate(id).orElseThrow();
        checkPassenger(actor, booking, stop);
        if (stop != (boarding ? booking.getBoardingStopId() : booking.getAlightingStopId()))
            throw conflict("WRONG_VOYAGE_STOP", "예약 기항지에서 처리해 주세요.");
        String action = boarding ? "BOARD" : "ALIGHT";
        var existing =
                passengerEvents.findByPassengerId(id).stream()
                        .filter(e -> action.equals(e.getEventType()))
                        .findFirst();
        if (existing.isPresent()) return event(existing.get());
        var state = vehicles.lockStop(stop);
        boolean allowed =
                boarding
                        ? state.boardingAllowed() && "BOARDING".equals(state.status())
                        : state.alightingAllowed()
                                && List.of("ARRIVED", "BOARDING").contains(state.status());
        if (!List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(booking.getStatus())
                || !"BOARDING".equals(voyage.getStatus())
                || !(boarding ? "RESERVED" : "BOARDED").equals(p.getStatus()))
            throw conflict("INVALID_PASSENGER_STATE", "승하선할 수 없는 상태입니다.");
        if (!state.alongside() || !allowed)
            throw conflict("STOP_NOT_OPERATING", "현재 운영 기항지에서 처리해 주세요.");
        Instant now = Instant.now().truncatedTo(MICROS);
        p.setStatus(boarding ? "BOARDED" : "ALIGHTED");
        if (boarding) p.setBoardedAt(now);
        else p.setAlightedAt(now);
        passengers.save(p);
        var e = PassengerEvent.createForAdmin();
        e.setPassengerId(id);
        e.setReservationId(booking.getId());
        e.setVoyageId(voyage.getId());
        e.setVoyageStopId(stop);
        e.setActorId(actor);
        e.setEventType(action);
        e.setOccurredAt(now);
        return event(passengerEvents.saveAndFlush(e));
    }

    // 선박 담당자는 담당 선박의 승객 이력을, 현장 담당자는 지정한 기항지의 이력만 조회한다.
    public List<OperationEvent> passengerEvents(long actor, long id, Long stop) {
        var role = operator(actor);
        if (role == AdminRole.FIELD_MANAGER && stop == null)
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "VOYAGE_STOP_REQUIRED", "기항지를 지정해 주세요.");
        var p = passengers.findById(id).orElseThrow(ShipOperationsService::missing);
        checkPassenger(
                actor,
                reservations.findById(p.getReservationId()).orElseThrow(),
                stop == null ? 0 : stop);
        return passengerEvents.findByPassengerId(id).stream()
                .filter(e -> role != AdminRole.FIELD_MANAGER || e.getVoyageStopId().equals(stop))
                .sorted(
                        Comparator.comparing(PassengerEvent::getOccurredAt)
                                .thenComparing(PassengerEvent::getId))
                .map(this::event)
                .toList();
    }

    // 담당 선박 차량의 운영 이력을 최신 순으로 조회한다.
    public AdminPage<OperationEvent> vehicleEvents(long actor, long id, int page, int size) {
        manager(actor);
        vehicles.findAssignedTarget(actor, id, false).orElseThrow(ShipOperationsService::missing);
        return page(
                vehicleEvents.findByReservationVehicleId(id).stream()
                        .sorted(
                                Comparator.comparing(VehicleEvent::getOccurredAt)
                                        .thenComparing(VehicleEvent::getId)
                                        .reversed())
                        .map(this::event)
                        .toList(),
                page,
                size);
    }

    // 담당 선박 차량의 실제 좌표를 조회한다.
    // 배치안의 계획 좌표와 구분한다.
    public CurrentPosition position(long actor, long id) {
        manager(actor);
        vehicles.findAssignedTarget(actor, id, false).orElseThrow(ShipOperationsService::missing);
        return new CurrentPosition(
                id, json.view(vehicleRows.findById(id).orElseThrow().getActualPosition()));
    }

    // 현재 입항한 선박의 LOADED 차량만 실제 좌표를 변경한다.
    // 갑판·좌표·요청 키를 검증하고 변경 전후 위치를 이력에 남긴다.
    @Transactional
    public OperationEvent recordPosition(long actor, long id, String key, PositionRequest request) {
        manager(actor);
        var target = vehicles.lockTarget(actor, id).orElseThrow(ShipOperationsService::missing);
        var position =
                mapper.createObjectNode()
                        .put("deckId", request.deckId())
                        .put("xMm", request.xMm())
                        .put("yMm", request.yMm())
                        .put("rotationDeg", 0);
        var previous = vehicleEvents.findByIdempotencyKey(key);
        if (previous.isPresent()) {
            var e = previous.get();
            if (e.getReservationVehicleId() == id
                    && e.getActorId() == actor
                    && e.getVoyageStopId().equals(request.voyageStopId())
                    && "POSITION".equals(e.getEventType())
                    && ReservationVehicle.fixPositionRotation(e.getDetails().path("position")).equals(json.persist(position)))
                return event(e);
            throw conflict("IDEMPOTENCY_KEY_CONFLICT", "다른 작업에 사용한 요청 키입니다.");
        }
        if (!"LOADED".equals(target.status())
                || !"BOARDING".equals(target.voyageStatus())
                || !vehicles.canReadStop(actor, target.voyageId(), request.voyageStopId(), true)
                || !vehicles.lockStop(request.voyageStopId()).alongside())
            throw conflict("INVALID_POSITION_STATE", "현재 기항지의 선적 차량만 위치를 변경할 수 있습니다.");
        var voyage = voyages.findById(target.voyageId()).orElseThrow();
        var deck =
                decks.findById(request.deckId())
                        .orElseThrow(() -> conflict("INVALID_DECK_POSITION", "갑판 좌표를 확인해 주세요."));
        if (!deck.getVesselId().equals(voyage.getVesselId())
                || !"ACTIVE".equals(deck.getStatus())
                || request.xMm() >= deck.getLengthMm()
                || request.yMm() >= deck.getWidthMm())
            throw conflict("INVALID_DECK_POSITION", "갑판 좌표를 확인해 주세요.");
        var v = vehicleRows.findByIdForUpdate(id).orElseThrow();
        var details = mapper.createObjectNode();
        details.set("previousPosition", json.view(v.getActualPosition()));
        details.set("position", position);
        var e = VehicleEvent.createForAdmin();
        e.setReservationVehicleId(id);
        e.setVoyageId(v.getVoyageId());
        e.setVoyageStopId(request.voyageStopId());
        e.setActorId(actor);
        e.setEventType("POSITION");
        e.setIdempotencyKey(key);
        e.setOccurredAt(Instant.now().truncatedTo(MICROS));
        e.setDetails(json.persist(details));
        v.setActualPosition(json.persist(position));
        vehicleRows.save(v);
        return event(vehicleEvents.saveAndFlush(e));
    }

    private void checkPassenger(long actor, Reservation reservation, long stop) {
        if (scopes.role(actor) == AdminRole.VESSEL_MANAGER) {
            try {
                scopes.requireVessel(
                        actor,
                        voyages.findById(reservation.getVoyageId()).orElseThrow().getVesselId(),
                        false);
            } catch (AdminRequestException failure) {
                throw missing();
            }
        } else if ((reservation.getBoardingStopId() != stop
                        && reservation.getAlightingStopId() != stop)
                || !vehicles.canReadStop(actor, reservation.getVoyageId(), stop, false)) {
            throw missing();
        }
    }

    private AdminRole operator(long actor) {
        var role = scopes.role(actor);
        if (role != AdminRole.FIELD_MANAGER && role != AdminRole.VESSEL_MANAGER)
            throw AdminScopeService.forbidden();
        return role;
    }

    private void manager(long actor) {
        if (scopes.role(actor) != AdminRole.VESSEL_MANAGER) throw AdminScopeService.forbidden();
    }

    private OperationEvent event(PassengerEvent e) {
        return new OperationEvent(
                e.getId(),
                e.getVoyageStopId(),
                e.getActorId(),
                e.getEventType(),
                time(e.getOccurredAt()),
                null);
    }

    private OperationEvent event(VehicleEvent e) {
        return new OperationEvent(
                e.getId(),
                e.getVoyageStopId(),
                e.getActorId(),
                e.getEventType(),
                time(e.getOccurredAt()),
                json.view(positionDetails(e)));
    }

    // 과거 위치 변경 이력에서도 반환 각도를 현재 계약으로 맞춘다.
    private com.fasterxml.jackson.databind.JsonNode positionDetails(VehicleEvent event) {
        var details = event.getDetails();
        if (!"POSITION".equals(event.getEventType())
                || !(details instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) {
            return details;
        }
        var result = object.deepCopy();
        if (object.has("position")) result.set("position", ReservationVehicle.fixPositionRotation(object.get("position")));
        if (object.has("previousPosition")) result.set("previousPosition", ReservationVehicle.fixPositionRotation(object.get("previousPosition")));
        return result;
    }

    private static OffsetDateTime time(Instant at) {
        return at == null ? null : at.atOffset(ZoneOffset.UTC);
    }

    private static <T> AdminPage<T> page(List<T> rows, int page, int size) {
        return new AdminPage<>(
                rows.stream().skip((long) page * size).limit(size).toList(),
                page,
                size,
                rows.size(),
                (rows.size() + size - 1) / size);
    }

    private static AdminRequestException conflict(String code, String detail) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, detail);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "담당 운영 항목을 찾을 수 없습니다.");
    }

    public record PassengerProgress(
            long passengerId,
            long reservationId,
            String reservationNumber,
            String name,
            String ticketNumber,
            String status,
            long boardingStopId,
            long alightingStopId,
            OffsetDateTime boardedAt,
            OffsetDateTime alightedAt) {}

    public record OperationEvent(
            long eventId,
            long voyageStopId,
            long actorId,
            String eventType,
            OffsetDateTime occurredAt,
            JsonNode details) {}

    public record PositionRequest(
            @NotNull @Positive Long voyageStopId,
            @NotNull @Positive Long deckId,
            @NotNull @PositiveOrZero Integer xMm,
            @NotNull @PositiveOrZero Integer yMm,
            Integer rotationDeg) {}

    public record CurrentPosition(long reservationVehicleId, JsonNode actualPosition) {}

    private record PassengerTarget(
            String status,
            long reservation,
            long voyage,
            String reservationStatus,
            String voyageStatus,
            long boardingStop,
            long alightingStop) {}

    private record RecordedPosition(long vehicle, OperationEvent event) {}
}
