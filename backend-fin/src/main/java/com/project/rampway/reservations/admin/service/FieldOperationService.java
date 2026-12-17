package com.project.rampway.reservations.admin.service;

import static java.time.temporal.ChronoUnit.MICROS;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.plates.repository.PlateLogRepository;
import com.project.rampway.ports.repository.PortRepository;
import com.project.rampway.reservations.entity.*;
import com.project.rampway.reservations.repository.*;
import com.project.rampway.security.AdminRole;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;

import jakarta.validation.constraints.*;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

// 담당 기항지의 차량 접수·계근·대기장 입출차를 처리하고 차량 상태와 운영 이력을 함께 저장한다.
@Service
@Transactional(readOnly = true)
public class FieldOperationService {
    private final ReservationVehicleRepository vehicles;
    private final ReservationRepository reservations;
    private final VehicleEventRepository events;
    private final PassengerRepository passengers;
    private final VoyageRepository voyages;
    private final VoyageStopRepository stops;
    private final VesselRepository vessels;
    private final PortRepository ports;
    private final PlateLogRepository plates;
    private final AdminScopeService scopes;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public FieldOperationService(
            ReservationVehicleRepository vehicles,
            ReservationRepository reservations,
            VehicleEventRepository events,
            PassengerRepository passengers,
            VoyageRepository voyages,
            VoyageStopRepository stops,
            VesselRepository vessels,
            PortRepository ports,
            PlateLogRepository plates,
            AdminScopeService scopes,
            JpaJson json,
            ObjectMapper mapper) {
        this.vehicles = vehicles;
        this.reservations = reservations;
        this.events = events;
        this.passengers = passengers;
        this.voyages = voyages;
        this.stops = stops;
        this.vessels = vessels;
        this.ports = ports;
        this.plates = plates;
        this.scopes = scopes;
        this.json = json;
        this.mapper = mapper;
    }

    // 담당 기항지·예약·차량 상태를 잠가 접수·계근·입출차·계근기 배정을 처리한다.
    // 요청 키 재사용을 검사하고 상태와 운영 이벤트를 함께 저장한다.
    @Transactional
    public Event perform(
            long actor, long vehicle, String key, Action action, VehicleRequest request) {
        validate(action, request);
        var v = target(actor, vehicle, request.voyageStopId(), true);
        var previous = events.findByIdempotencyKey(key);
        var details = mapper.createObjectNode();
        if (request.code() != null) details.put("code", request.code());
        if (request.plateLogId() != null) details.put("plateLogId", request.plateLogId());
        // 같은 요청 키는 차량·작업·기항지·입력 값까지 같을 때만 기존 결과를 돌려주고 다른 작업으로 재사용하지 못하게 한다.
        if (previous.isPresent()) {
            var e = previous.get();
            if (e.getActorId() == actor
                    && e.getReservationVehicleId() == vehicle
                    && e.getVoyageStopId().equals(request.voyageStopId())
                    && action.name().equals(e.getEventType())
                    && Objects.equals(e.getDetails(), json.persist(details))
                    && (e.getMeasuredWeightKg() == null
                            ? request.weightKg() == null
                            : request.weightKg() != null
                                    && e.getMeasuredWeightKg().compareTo(request.weightKg()) == 0))
                return event(e);
            throw conflict("IDEMPOTENCY_KEY_CONFLICT", "다른 작업에 사용한 요청 키입니다.");
        }
        var stop = stops.findById(request.voyageStopId()).orElseThrow();
        var booking = reservations.findById(v.getReservationId()).orElseThrow();
        var voyage = voyages.findById(v.getVoyageId()).orElseThrow();
        require(
                Boolean.TRUE.equals(stop.getBoardingAllowed())
                        && stop.getActualDepartureAt() == null
                        && !List.of("DEPARTED", "COMPLETED", "CANCELLED").contains(stop.getStatus())
                        && List.of("SCHEDULED", "BOARDING", "DELAYED").contains(voyage.getStatus())
                        && active(booking),
                "접수 가능한 확정 예약만 처리할 수 있습니다.");
        boolean checked = "CHECKED_IN".equals(v.getStatus());
        boolean reserved = "RESERVED".equals(v.getStatus());
        boolean outside = "TEMP_EXIT".equals(v.getYardState());
        // 번호판 로그가 있으면 동일 운항·기항지에서 인식한 값인지 확인한 뒤 예약 차량 번호와 대조한다.
        if (request.plateLogId() != null) {
            var p = plates.findById(request.plateLogId()).orElseThrow();
            require(
                    p.getVoyageStopId().equals(request.voyageStopId())
                            && p.getVoyageId().equals(v.getVoyageId())
                            && ("SUCCESS".equals(p.getStatus()) || p.getCorrectedAt() != null)
                            && (p.getReservationVehicleId() == null
                                    || p.getReservationVehicleId() == vehicle)
                            && normalize(v.getPlateNumber())
                                    .equals(
                                            normalize(
                                                    p.getCorrectedPlateNumber() == null
                                                            ? p.getPlateNumber()
                                                            : p.getCorrectedPlateNumber())),
                    "번호판이 예약 차량과 일치하지 않습니다.");
        }
        Instant now = Instant.now().truncatedTo(MICROS);
        switch (action) {
            case CHECK_IN -> {
                require(reserved && !outside, "접수 대상 차량만 처리할 수 있습니다.");
                v.setStatus("CHECKED_IN");
                v.setCheckedInAt(now);
            }
            case WEIGH -> {
                require(checked && !outside && v.getScaleCode() != null, "접수와 계근기 배정이 필요합니다.");
                requireCapacity(v, request.weightKg());
                v.setActualWeightKg(request.weightKg());
            }
            case YARD_ENTRY -> {
                require((reserved || checked) && v.getYardState() == null, "이미 입차한 차량입니다.");
                v.setYardState("WAITING");
            }
            case YARD_EXIT -> {
                require(
                        (reserved || checked) && "WAITING".equals(v.getYardState()),
                        "대기 차량만 출차할 수 있습니다.");
                v.setYardState("TEMP_EXIT");
                v.setYardSpaceCode(null);
                v.setScaleCode(null);
            }
            case REENTRY -> {
                require((reserved || checked) && outside, "일시 출차한 차량만 재입차할 수 있습니다.");
                v.setYardState("WAITING");
            }
            case SCALE_ASSIGN -> {
                require(checked && !outside, "현장 접수 완료 차량이 필요합니다.");
                available(stop.getPortId(), vehicle, "scales", request.code());
                v.setScaleCode(request.code());
            }
            case SCALE_RELEASE -> {
                require(checked && v.getScaleCode() != null, "배정된 계근기가 없습니다.");
                v.setScaleCode(null);
            }
        }
        vehicles.save(v);
        // 차량 상태 변경과 작업 이력을 같은 트랜잭션에 저장해 이력만 남거나 상태만 바뀌는 것을 방지한다.
        var e = VehicleEvent.createForAdmin();
        e.setReservationVehicleId(vehicle);
        e.setVoyageId(v.getVoyageId());
        e.setVoyageStopId(request.voyageStopId());
        e.setActorId(actor);
        e.setEventType(action.name());
        e.setMeasuredWeightKg(request.weightKg());
        e.setIdempotencyKey(key);
        e.setOccurredAt(now);
        e.setDetails(json.persist(details));
        e.setPlateLogId(request.plateLogId());
        return event(events.saveAndFlush(e));
    }

    // 대기 차량에 항구 설정의 대기장 자리를 배정한다.
    // 항구 잠금으로 중복 점유를 검사한다.
    @Transactional
    public YardVehicle assignYardSpace(long actor, long vehicle, long stop, String code) {
        var v = target(actor, vehicle, stop, true);
        require(
                "WAITING".equals(v.getYardState())
                        && List.of("RESERVED", "CHECKED_IN").contains(v.getStatus()),
                "대기 차량만 배정할 수 있습니다.");
        var booking = reservations.findById(v.getReservationId()).orElseThrow();
        require(active(booking), "확정 예약이 필요합니다.");
        if (code != null)
            available(stops.findById(stop).orElseThrow().getPortId(), vehicle, "yardSpaces", code);
        v.setYardSpaceCode(code);
        return yardVehicle(vehicles.save(v));
    }

    // 담당 기항지의 대기·일시 출차 차량과 대기장·계근기 코드를 조회한다.
    public YardSummary yard(long actor, long stop, int page, int size) {
        field(actor, stop);
        var s = stops.findById(stop).orElseThrow();
        var ids =
                reservations.findByVoyageId(s.getVoyageId()).stream()
                        .filter(r -> r.getBoardingStopId() == stop && active(r))
                        .map(Reservation::getId)
                        .collect(java.util.stream.Collectors.toSet());
        var list =
                vehicles.findByVoyageId(s.getVoyageId()).stream()
                        .filter(
                                v ->
                                        ids.contains(v.getReservationId())
                                                && ("WAITING".equals(v.getYardState())
                                                        || "TEMP_EXIT".equals(v.getYardState())))
                        .sorted(Comparator.comparing(ReservationVehicle::getId))
                        .map(this::yardVehicle)
                        .toList();
        var config = json.view(ports.findById(s.getPortId()).orElseThrow().getEquipmentConfig());
        return new YardSummary(
                stop,
                s.getPortId(),
                codes(config, "yardSpaces"),
                codes(config, "scales"),
                page(list, page, size));
    }

    // 담당 기항지의 승하선 대상 차량인지 확인하고 해당 기항지의 운영 이력을 조회한다.
    public AdminPage<Event> vehicleEvents(long actor, long vehicle, long stop, int page, int size) {
        field(actor, stop);
        var v = vehicles.findById(vehicle).orElseThrow();
        var r = reservations.findById(v.getReservationId()).orElseThrow();
        if (r.getBoardingStopId() != stop && r.getAlightingStopId() != stop) throw missing();
        var list =
                events.findByReservationVehicleId(vehicle).stream()
                        .filter(e -> e.getVoyageStopId() == stop)
                        .sorted(
                                Comparator.comparing(VehicleEvent::getOccurredAt)
                                        .thenComparing(VehicleEvent::getId)
                                        .reversed())
                        .map(this::event)
                        .toList();
        return page(list, page, size);
    }

    // 담당 기항지를 확인하고 운항→예약→차량 순서로 잠가 현장 처리끼리 잠금 순서가 어긋나지 않게 한다.
    private ReservationVehicle target(long actor, long vehicle, long stop, boolean lock) {
        field(actor, stop);
        var initial = vehicles.findById(vehicle).orElseThrow(FieldOperationService::missing);
        if (lock) voyages.findByIdForUpdate(initial.getVoyageId()).orElseThrow();
        var r =
                lock
                        ? reservations.findByIdForUpdate(initial.getReservationId()).orElseThrow()
                        : reservations.findById(initial.getReservationId()).orElseThrow();
        if (r.getBoardingStopId() != stop) throw missing();
        return lock ? vehicles.findByIdForUpdate(vehicle).orElseThrow() : initial;
    }

    private void field(long actor, long stop) {
        if (scopes.role(actor) != AdminRole.FIELD_MANAGER) throw AdminScopeService.forbidden();
        scopes.requireStop(actor, stop, true);
    }

    // 항구 행을 잠근 뒤 설정 코드와 점유 차량을 확인해 서로 다른 운항에서 같은 장비를 중복 배정하지 않게 한다.
    private void available(long port, long vehicle, String group, String code) {
        var p = ports.findByIdForUpdate(port).orElseThrow();
        if (!codes(json.view(p.getEquipmentConfig()), group).contains(code))
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "UNKNOWN_EQUIPMENT", "등록된 장비 코드가 아닙니다.");
        var stopIds =
                stops.findAll((r, q, cb) -> cb.equal(r.get("portId"), port)).stream()
                        .map(s -> s.getId())
                        .collect(java.util.stream.Collectors.toSet());
        var bookingIds =
                reservations.findAll((r, q, cb) -> r.get("boardingStopId").in(stopIds)).stream()
                        .filter(this::active)
                        .map(Reservation::getId)
                        .collect(java.util.stream.Collectors.toSet());
        boolean busy =
                vehicles.findAll((r, q, cb) -> r.get("reservationId").in(bookingIds)).stream()
                        .anyMatch(
                                v ->
                                        v.getId() != vehicle
                                                && List.of("RESERVED", "CHECKED_IN")
                                                        .contains(v.getStatus())
                                                && code.equals(
                                                        "scales".equals(group)
                                                                ? v.getScaleCode()
                                                                : v.getYardSpaceCode()));
        if (busy) throw conflict("EQUIPMENT_ALREADY_ASSIGNED", "이미 배정된 장비입니다.");
    }

    // 입력한 실측 중량으로 해당 차량의 예상 중량을 대체하고 각 운항 구간의 승객·차량 합계가 선박 한도를 넘는지 검사한다.
    private void requireCapacity(ReservationVehicle vehicle, BigDecimal weight) {
        var voyage = voyages.findById(vehicle.getVoyageId()).orElseThrow();
        var vessel = vessels.findById(voyage.getVesselId()).orElseThrow();
        require(
                weight != null
                        && weight.signum() > 0
                        && weight.compareTo(vessel.getMaxVehicleWeightKg()) <= 0,
                "차량 중량 한도를 초과합니다.");
        var ordered = stops.findByVoyageIdOrderByStopOrder(voyage.getId());
        var all =
                reservations.findByVoyageId(voyage.getId()).stream()
                        .filter(
                                r ->
                                        active(r)
                                                || ("PENDING".equals(r.getStatus())
                                                        && r.getExpiresAt() != null
                                                        && r.getExpiresAt()
                                                                .isAfter(
                                                                        Instant.now()
                                                                                .truncatedTo(
                                                                                        MICROS))))
                        .toList();
        for (int index = 0; index + 1 < ordered.size(); index++) {
            int order = ordered.get(index).getStopOrder();
            BigDecimal total = BigDecimal.ZERO;
            for (var r : all) {
                if (r.getBoardingStopOrder() > order || r.getAlightingStopOrder() <= order)
                    continue;
                for (var v : vehicles.findByReservationId(r.getId())) {
                    if ("CANCELLED".equals(v.getStatus())) continue;
                    total =
                            total.add(
                                    v.getId().equals(vehicle.getId())
                                            ? weight
                                            : v.getActualWeightKg() == null
                                                    ? v.getWeightKg()
                                                    : v.getActualWeightKg());
                }
                for (var p : passengers.findByReservationId(r.getId()))
                    if (!List.of("CANCELLED", "NO_SHOW").contains(p.getStatus()))
                        total = total.add(p.getEstimatedWeightKg());
            }
            require(total.compareTo(vessel.getMaxTotalLoadKg()) <= 0, "구간 적재 중량 한도를 초과합니다.");
        }
    }

    private boolean active(Reservation r) {
        return List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(r.getStatus());
    }

    private List<String> codes(JsonNode config, String group) {
        var list = new ArrayList<String>();
        if (config.path(group).isObject()) {
            config.path(group).properties().forEach(e -> list.add(e.getKey()));
            return list;
        }
        for (var n : config.path(group)) {
            String code = n.isString() ? n.asString() : n.path("code").asString();
            if (!code.isBlank()) list.add(code);
        }
        return list;
    }

    private Event event(VehicleEvent e) {
        return new Event(
                e.getId(),
                e.getReservationVehicleId(),
                e.getVoyageStopId(),
                e.getActorId(),
                e.getEventType(),
                e.getMeasuredWeightKg(),
                e.getOccurredAt().atOffset(ZoneOffset.UTC),
                json.view(e.getDetails()));
    }

    private YardVehicle yardVehicle(ReservationVehicle v) {
        return new YardVehicle(
                v.getId(),
                v.getPlateNumber(),
                v.getStatus(),
                v.getYardState(),
                v.getYardSpaceCode(),
                v.getScaleCode(),
                v.getActualWeightKg());
    }

    private static <T> AdminPage<T> page(List<T> list, int page, int size) {
        return new AdminPage<>(
                list.stream().skip((long) page * size).limit(size).toList(),
                page,
                size,
                list.size(),
                (list.size() + size - 1) / size);
    }

    private static String normalize(String plate) {
        return plate == null ? "" : plate.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw conflict("INVALID_FIELD_STATE", message);
    }

    private static AdminRequestException conflict(String code, String message) {
        return new AdminRequestException(HttpStatus.CONFLICT, code, message);
    }

    private static AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "작업 대상을 찾을 수 없습니다.");
    }

    private static void validate(Action action, VehicleRequest r) {
        if ((action == Action.WEIGH) != (r.weightKg() != null)
                || (action == Action.SCALE_ASSIGN) != (r.code() != null)
                || r.plateLogId() != null && action != Action.CHECK_IN
                || r.code() != null && (r.code().isBlank() || !r.code().equals(r.code().strip())))
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "INVALID_FIELD_REQUEST", "작업 입력을 확인해 주세요.");
    }

    public enum Action {
        CHECK_IN,
        WEIGH,
        YARD_ENTRY,
        YARD_EXIT,
        REENTRY,
        SCALE_ASSIGN,
        SCALE_RELEASE
    }

    public record VehicleRequest(
            @NotNull @Positive Long voyageStopId,
            @Positive @Digits(integer = 9, fraction = 3) BigDecimal weightKg,
            @Size(max = 50) String code,
            @Positive Long plateLogId) {}

    public record Event(
            long eventId,
            long vehicleId,
            long voyageStopId,
            long actorId,
            String eventType,
            BigDecimal measuredWeightKg,
            OffsetDateTime occurredAt,
            JsonNode details) {}

    public record YardVehicle(
            long reservationVehicleId,
            String plateNumber,
            String status,
            String yardState,
            String yardSpaceCode,
            String scaleCode,
            BigDecimal actualWeightKg) {}

    public record YardSummary(
            long voyageStopId,
            long portId,
            List<String> yardSpaceCodes,
            List<String> scaleCodes,
            AdminPage<YardVehicle> vehicles) {}

    private record Target(
            String status,
            String yardState,
            String scaleCode,
            String reservationStatus,
            String voyageStatus,
            long voyage,
            long port,
            BigDecimal weightLimit,
            boolean stopOpen,
            String plateNumber) {}
}
