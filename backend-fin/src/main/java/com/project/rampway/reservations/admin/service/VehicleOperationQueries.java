package com.project.rampway.reservations.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.members.repository.*;
import com.project.rampway.placement.entity.VehiclePlacement;
import com.project.rampway.placement.repository.*;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.reservations.admin.entity.BookingChannel;
import com.project.rampway.reservations.admin.dto.*;
import com.project.rampway.reservations.entity.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.voyages.repository.*;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.entity.VehicleModel;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

// 예약·차량·승인 배치·현재 기항지를 대조하고 선적·하선 처리에 필요한 조회·잠금과 이벤트·상태 저장을 제공한다.
@Service
public class VehicleOperationQueries {
    private final ReservationVehicleRepository vehicles;
    private final ReservationRepository reservations;
    private final PassengerRepository passengers;
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VesselAssignmentRepository vesselAssignments;
    private final StopAssignmentRepository stopAssignments;
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final VehicleEventRepository events;
    private final PlateLogRepository plates;
    private final VehicleModelRepository models;

    public VehicleOperationQueries(
            ReservationVehicleRepository vehicles,
            ReservationRepository reservations,
            PassengerRepository passengers,
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VesselAssignmentRepository vesselAssignments,
            StopAssignmentRepository stopAssignments,
            PlacementPlanRepository plans,
            VehiclePlacementRepository placements,
            VehicleEventRepository events,
            PlateLogRepository plates,
            VehicleModelRepository models) {
        this.vehicles = vehicles;
        this.reservations = reservations;
        this.passengers = passengers;
        this.voyages = voyages;
        this.stops = stops;
        this.vesselAssignments = vesselAssignments;
        this.stopAssignments = stopAssignments;
        this.plans = plans;
        this.placements = placements;
        this.events = events;
        this.plates = plates;
        this.models = models;
    }

    // 운항 소속과 선박·기항지 활성 배정을 함께 검사한다.
    public boolean canReadStop(long actor, long voyage, long stop, boolean vesselManager) {
        return stops.findById(stop).filter(s -> s.getVoyageId() == voyage).isPresent()
                && (vesselManager
                        ? voyages.findById(voyage)
                                .filter(
                                        v ->
                                                vesselAssignments
                                                        .existsByMemberIdAndVesselIdAndEndedAtIsNull(
                                                                actor, v.getVesselId()))
                                .isPresent()
                        : stopAssignments.existsByMemberIdAndVoyageStopIdAndEndedAtIsNull(
                                actor, stop));
    }

    // 같은 운항·기항지에서 성공하거나 수동 보정한 인식 번호판만 조회한다.
    public Optional<String> plateAtStop(long voyage, long stop, long id) {
        return plateAtStop(voyage, stop, id, null);
    }

    // 같은 운항·기항지에서 성공하거나 수동 보정한 인식 번호판만 조회한다.
    public Optional<String> plateAtStop(long voyage, long stop, long id, Long vehicle) {
        return plates.findById(id)
                .filter(p -> p.getVoyageId() == voyage && p.getVoyageStopId() == stop)
                .filter(p -> "SUCCESS".equals(p.getStatus()) || p.getCorrectedPlateNumber() != null)
                .filter(
                        p ->
                                vehicle == null
                                        || p.getReservationVehicleId() == null
                                        || p.getReservationVehicleId().equals(vehicle))
                .map(
                        p ->
                                p.getCorrectedPlateNumber() == null
                                        ? p.getPlateNumber()
                                        : p.getCorrectedPlateNumber())
                .filter(p -> !p.isBlank());
    }

    public enum VehicleQueue {
        ALL,
        BOARDING_ALL,
        CHECK_IN_PENDING,
        VERIFICATION_PENDING
    }

    // 운항과 선택 기항지가 같은 예약 조회 범위인지 확인한다.
    public boolean hasBookingScope(long voyage, Long stop) {
        return voyages.existsById(voyage)
                && (stop == null
                        || stops.findById(stop).filter(s -> s.getVoyageId() == voyage).isPresent());
    }

    private List<Reservation> bookings(long voyage, Long stop) {
        return reservations.findByVoyageId(voyage).stream()
                .filter(
                        r ->
                                List.of("CONFIRMED", "PARTIALLY_CANCELLED", "COMPLETED")
                                        .contains(r.getStatus()))
                .filter(
                        r ->
                                stop == null
                                        || r.getBoardingStopId().equals(stop)
                                        || r.getAlightingStopId().equals(stop))
                .sorted(Comparator.comparing(Reservation::getId))
                .toList();
    }

    // 유효 예약 목록과 ONLINE·ONSITE 건수를 같은 조건으로 집계한다.
    public BookingOverview bookings(long voyage, Long stop, BookingChannel channel, Pageable page) {
        var scope = ReservationListSpecs.bookings(voyage, stop);
        long online = reservations.count(scope.and((r, q, cb) -> cb.equal(r.get("bookingChannel"), "ONLINE")));
        long onsite = reservations.count(scope.and((r, q, cb) -> cb.equal(r.get("bookingChannel"), "ONSITE")));
        var filtered = channel == null ? scope : scope.and((r, q, cb) -> cb.equal(r.get("bookingChannel"), channel.name()));
        var selected = reservations.findAll(filtered, org.springframework.data.domain.PageRequest.of(
                page.getPageNumber(), page.getPageSize(), Sort.by("id")));
        var ids = selected.getContent().stream().map(Reservation::getId).toList();
        var peopleCounts = passengers.findByReservationIdIn(ids).stream().filter(p -> !"CANCELLED".equals(p.getStatus()))
                .collect(java.util.stream.Collectors.groupingBy(Passenger::getReservationId, java.util.stream.Collectors.counting()));
        var carCounts = vehicles.findByReservationIdIn(ids).stream().filter(v -> !"CANCELLED".equals(v.getStatus()))
                .collect(java.util.stream.Collectors.groupingBy(ReservationVehicle::getReservationId, java.util.stream.Collectors.counting()));
        var rows = selected.getContent().stream().map(r -> new BookingProgress(r.getId(), r.getReservationNumber(),
                r.getBookerType(), r.getBookerName(), r.getStatus(), r.getBoardingStopId(), r.getAlightingStopId(),
                peopleCounts.getOrDefault(r.getId(), 0L), carCounts.getOrDefault(r.getId(), 0L),
                BookingChannel.valueOf(r.getBookingChannel()))).toList();
        return new BookingOverview(
                rows,
                page.getPageNumber(),
                page.getPageSize(),
                selected.getTotalElements(),
                selected.getTotalPages(),
                new BookingOverview.ChannelCounts(online, onsite));
    }

    // 기항지 차량 상태와 승인 계획의 선적·하선 순서를 함께 조회한다.
    public Page<VehicleProgress> progress(
            long voyage, long stop, String plate, VehicleQueue queue, Pageable page) {
        var scope = ReservationListSpecs.vehicles(voyage, stop, queue != VehicleQueue.ALL);
        org.springframework.data.jpa.domain.Specification<ReservationVehicle> filter = (v, q, cb) -> {
            var predicates = new ArrayList<jakarta.persistence.criteria.Predicate>();
            if (!plate.isEmpty()) predicates.add(cb.equal(cb.upper(cb.function("regexp_replace", String.class,
                    v.get("plateNumber"), cb.literal("[[:space:]-]"), cb.literal(""), cb.literal("g"))), plate));
            if (queue == VehicleQueue.CHECK_IN_PENDING) predicates.add(cb.equal(v.get("status"), "RESERVED"));
            if (queue == VehicleQueue.VERIFICATION_PENDING) {
                predicates.add(cb.equal(v.get("status"), "CHECKED_IN"));
                predicates.add(cb.isNull(v.get("actualWeightKg")));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        var all = vehicles.findAll(scope.and(filter), org.springframework.data.domain.PageRequest.of(
                page.getPageNumber(), page.getPageSize(), Sort.by("id")));
        var map = reservations.findAllById(all.getContent().stream().map(ReservationVehicle::getReservationId).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(Reservation::getId, r -> r));
        var modelIds = all.getContent().stream().map(ReservationVehicle::getVehicleModelId)
                .filter(Objects::nonNull).distinct().toList();
        var modelMap = models.findAllById(modelIds).stream()
                .collect(java.util.stream.Collectors.toMap(VehicleModel::getId, m -> m));
        var approved =
                plans.findByVoyageStopId(stop).stream()
                        .filter(p -> "APPROVED".equals(p.getStatus()))
                        .findFirst();
        Map<Long, VehiclePlacement> positions =
                approved.map(
                                p ->
                                        placements.findByPlacementPlanIdAndReservationVehicleIdIn(p.getId(),
                                                all.getContent().stream().map(ReservationVehicle::getId).toList()).stream()
                                                .collect(
                                                        java.util.stream.Collectors.toMap(
                                                                VehiclePlacement
                                                                        ::getReservationVehicleId,
                                                                pv -> pv)))
                        .orElse(Map.of());
        var rows =
                all.getContent().stream()
                        .map(
                                v -> {
                                    var r = map.get(v.getReservationId());
                                    var p = positions.get(v.getId());
                                    var model = modelMap.get(v.getVehicleModelId());
                                    return new VehicleProgress(
                                            v.getId(),
                                            r.getId(),
                                            r.getReservationNumber(),
                                            r.getBoardingStopId(),
                                            r.getAlightingStopId(),
                                            v.getPlateNumber(),
                                            v.getVehicleType(),
                                            model == null ? null : model.getModelName(),
                                            model == null ? null : model.getTrimName(),
                                            v.getStatus(),
                                            v.getYardState(),
                                            v.getScaleCode(),
                                            v.getActualWeightKg(),
                                            time(v.getCheckedInAt()),
                                            time(v.getLoadedAt()),
                                            time(v.getUnloadedAt()),
                                            p == null ? null : p.getLoadingOrder(),
                                            p == null ? null : p.getUnloadingOrder(),
                                            p == null ? null : p.getVesselDeckId(),
                                            p == null ? null : p.getXMm(),
                                            p == null ? null : p.getYMm(),
                                            0);
                                })
                        .toList();
        return new PageImpl<>(rows, page, all.getTotalElements());
    }

    // 선적·하선할 차량의 담당 선박을 확인하고 운항·예약·차량을 잠근다.
    public Optional<VehicleTarget> lockTarget(long actor, long vehicle) {
        return findAssignedTarget(actor, vehicle, true);
    }

    // 활성 선박 배정에 포함된 차량을 찾으며 변경 시 운항·예약·차량을 잠근다.
    public Optional<VehicleTarget> findAssignedTarget(long actor, long vehicle, boolean lock) {
        return findAssignedTarget(actor, vehicle, lock, false);
    }

    // 호출자가 담당 기항지 권한을 검증한 현장 승선 처리에만 사용한다.
    Optional<VehicleTarget> findAssignedTarget(long actor, long vehicle, boolean lock, boolean fieldAuthorized) {
        var initial = vehicles.findById(vehicle);
        if (initial.isEmpty()) return Optional.empty();
        var voyage =
                lock
                        ? voyages.findByIdForUpdate(initial.get().getVoyageId()).orElseThrow()
                        : voyages.findById(initial.get().getVoyageId()).orElseThrow();
        if (!fieldAuthorized && !vesselAssignments.existsByMemberIdAndVesselIdAndEndedAtIsNull(
                actor, voyage.getVesselId())) return Optional.empty();
        var r =
                lock
                        ? reservations
                                .findByIdForUpdate(initial.get().getReservationId())
                                .orElseThrow()
                        : reservations.findById(initial.get().getReservationId()).orElseThrow();
        var v = lock ? vehicles.findByIdForUpdate(vehicle).orElseThrow() : initial.get();
        return Optional.of(
                new VehicleTarget(
                        voyage.getId(),
                        v.getStatus(),
                        r.getStatus(),
                        voyage.getStatus(),
                        r.getBoardingStopId(),
                        r.getAlightingStopId(),
                        v.getActualWeightKg(),
                        v.getYardState()));
    }

    // 기항지를 잠가 실제 입항했고 아직 출항하지 않은 현재 기항지인지 확인한다.
    public String rampState(long id) {
        return stops.findById(id).orElseThrow().getRampState();
    }

    public Stop lockStop(long id) {
        var s = stops.findByIdForUpdate(id).orElseThrow();
        boolean current =
                s.getActualArrivalAt() != null
                        && s.getActualDepartureAt() == null
                        && stops.findByVoyageId(s.getVoyageId()).stream()
                                .noneMatch(
                                        l ->
                                                l.getStopOrder() > s.getStopOrder()
                                                        && l.getActualArrivalAt() != null);
        return new Stop(
                s.getStatus(),
                Boolean.TRUE.equals(s.getBoardingAllowed()),
                Boolean.TRUE.equals(s.getAlightingAllowed()),
                current);
    }

    // 해당 차량이 포함된 기항지의 승인 배치안 ID를 찾는다.
    public Optional<Long> approvedPlan(long stop, long vehicle) {
        return plans.findByVoyageStopId(stop).stream()
                .filter(
                        p ->
                                "APPROVED".equals(p.getStatus())
                                        && placements
                                                .findByPlacementPlanIdAndReservationVehicleId(
                                                        p.getId(), vehicle)
                                                .isPresent())
                .map(p -> p.getId())
                .findFirst();
    }

    // 같은 요청 키에 저장된 선적·하선 완료 이벤트를 조회한다.
    public Optional<RecordedEvent> eventByKey(String key) {
        return events.findByIdempotencyKey(key)
                .map(
                        e ->
                                new RecordedEvent(
                                        e.getActorId(),
                                        e.getEventType(),
                                        new VehicleCompletion(
                                                e.getId(),
                                                e.getReservationVehicleId(),
                                                e.getVoyageId(),
                                                e.getVoyageStopId(),
                                                "LOAD".equals(e.getEventType())
                                                        ? "LOADED"
                                                        : "UNLOAD".equals(e.getEventType())
                                                                ? "UNLOADED"
                                                                : null,
                                                time(e.getOccurredAt()), transitEvent(e))));
    }

    // 요청 키·이전 상태·완료 상태를 차량 이벤트로 저장한다.
    public Optional<VehicleCompletion> record(
            VehicleOperation operation,
            long actor,
            long vehicle,
            long voyage,
            long stop,
            Long plan,
            String key,
            String previous,
            tools.jackson.databind.JsonNode transitEvent) {
        if (events.findByIdempotencyKey(key).isPresent()) return Optional.empty();
        var e = VehicleEvent.createForAdmin();
        e.setReservationVehicleId(vehicle);
        e.setVoyageId(voyage);
        e.setVoyageStopId(stop);
        e.setActorId(actor);
        e.setEventType(operation.name());
        e.setPlacementPlanId(plan);
        e.setIdempotencyKey(key);
        // 미래 시각으로 접수한 운항도 선행 기록보다 앞선 승하선 시각을 저장하지 않는다.
        var vehicleState = vehicles.findByIdForUpdate(vehicle).orElseThrow();
        e.setOccurredAt(operationTime(Instant.now(), vehicleState.getCheckedInAt(), vehicleState.getLoadedAt()));
        var details =
                new com.fasterxml.jackson.databind.ObjectMapper()
                        .createObjectNode()
                        .put("previousStatus", previous)
                        .put("status", operation.completedStatus);
        if (transitEvent != null) {
            try { details.set("transitEvent", new com.fasterxml.jackson.databind.ObjectMapper().readTree(transitEvent.toString())); }
            catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalStateException(ex); }
        }
        e.setDetails(details);
        events.saveAndFlush(e);
        return Optional.of(
                new VehicleCompletion(
                        e.getId(),
                        vehicle,
                        voyage,
                        stop,
                        operation.completedStatus,
                        time(e.getOccurredAt()), transitEvent));
    }

    private static tools.jackson.databind.JsonNode transitEvent(VehicleEvent event) {
        var node = event.getDetails() == null ? null : event.getDetails().get("transitEvent");
        return node == null || node.isNull() ? null : new tools.jackson.databind.ObjectMapper().readTree(node.toString());
    }

    // 선적·하선 상태와 시각을 갱신한다.
    // 선적 시 승인 좌표를 실제 위치로 반영하고 하선 시 위치를 비운다.
    public void update(VehicleOperation operation, VehicleCompletion e) {
        var v = vehicles.findByIdForUpdate(e.reservationVehicleId()).orElseThrow();
        v.setStatus(e.status());
        if (operation == VehicleOperation.LOAD) {
            v.setLoadedAt(e.occurredAt().toInstant());
            if (v.getYardState() != null) v.setYardState("LEFT");
            v.setYardSpaceCode(null);
            var event = events.findById(e.eventId()).orElseThrow();
            var p =
                    placements
                            .findByPlacementPlanIdAndReservationVehicleId(
                                    event.getPlacementPlanId(), v.getId())
                            .orElseThrow();
            v.setActualPosition(
                    new com.fasterxml.jackson.databind.ObjectMapper()
                            .createObjectNode()
                            .put("deckId", p.getVesselDeckId())
                            .put("xMm", p.getXMm())
                            .put("yMm", p.getYMm())
                            .put("rotationDeg", p.getRotationDeg()));
        } else {
            v.setUnloadedAt(e.occurredAt().toInstant());
            v.setActualPosition(null);
        }
        vehicles.save(v);
    }

    // 실제 승선하지 않은 차량만 미탑승으로 기록한다.
    public void markNoShow(long actor, long vehicle, long voyage, long stop, String key) {
        var v = vehicles.findByIdForUpdate(vehicle).orElseThrow();
        if (v.getLoadedAt() != null || v.getActualPosition() != null
                || events.findByReservationVehicleId(vehicle).stream()
                        .anyMatch(e -> "LOAD".equals(e.getEventType())))
            throw new com.project.rampway.common.exception.AdminRequestException(
                    org.springframework.http.HttpStatus.CONFLICT, "VEHICLE_ALREADY_LOADED", "실제 선적 기록이 있는 차량은 미탑승 처리할 수 없습니다.");
        var event = VehicleEvent.createForAdmin();
        event.setReservationVehicleId(vehicle);
        event.setVoyageId(voyage);
        event.setVoyageStopId(stop);
        event.setActorId(actor);
        event.setEventType("NO_SHOW");
        event.setIdempotencyKey(key);
        event.setOccurredAt(operationTime(Instant.now(), v.getCheckedInAt(), v.getLoadedAt()));
        event.setDetails(new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()
                .put("previousStatus", v.getStatus()).put("status", "NO_SHOW"));
        events.saveAndFlush(event);
        v.setStatus("NO_SHOW");
        v.setYardState("LEFT");
        v.setYardSpaceCode(null);
        vehicles.save(v);
    }

    private static OffsetDateTime time(Instant at) {
        return at == null ? null : at.atOffset(ZoneOffset.UTC);
    }

    // DB의 승하선 시각 순서 제약과 이벤트 시각을 함께 유지한다.
    static Instant operationTime(Instant now, Instant... previous) {
        Instant result = now;
        for (Instant time : previous) {
            if (time != null && time.isAfter(result)) result = time;
        }
        return result.truncatedTo(MICROS);
    }

    public record VehicleTarget(
            long voyageId,
            String status,
            String reservationStatus,
            String voyageStatus,
            long boardingStopId,
            long alightingStopId,
            BigDecimal actualWeightKg,
            String yardState) {}

    public record Stop(
            String status, boolean boardingAllowed, boolean alightingAllowed, boolean alongside) {}

    public record RecordedEvent(long actorId, String eventType, VehicleCompletion completion) {}
}
