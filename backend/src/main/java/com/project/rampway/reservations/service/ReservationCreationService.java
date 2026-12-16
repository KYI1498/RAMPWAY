package com.project.rampway.reservations.service;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.project.rampway.auth.dto.AuthDtos;
import com.project.rampway.auth.service.GuestSessions;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.reservations.dto.ReservationDtos;
import com.project.rampway.reservations.entity.Passenger;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.PassengerRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import com.project.rampway.vehicles.service.VehicleService;
import com.project.rampway.voyages.dto.VoyageDtos.AvailabilityRequest;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 회원과 비회원의 편도 여객·차량 예약을 저장하고 결제 대기 자리를 확보한다.
@Service
public class ReservationCreationService {
    private final MemberRepository members;
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final ReservationRepository reservations;
    private final PassengerRepository passengers;
    private final ReservationVehicleRepository reservationVehicles;
    private final VehicleRepository vehicles;
    private final VehicleModelRepository models;
    private final PlacementPreviewVerifier previewVerifier;
    private final ReservationAvailabilityQueryService availability;
    private final ReservationQuoteService quotes;
    private final ReservationLoadProperties loads;
    private final GuestSessions guests;
    private final EntityManager entityManager;
    private final Duration holdDuration;
    private final ReservationSpacePolicy spacePolicy;

    public ReservationCreationService(MemberRepository members, VoyageStopRepository stops,
                                      VoyageSegmentRepository segments, ReservationRepository reservations,
                                      PassengerRepository passengers, ReservationVehicleRepository reservationVehicles,
                                      VehicleRepository vehicles, VehicleModelRepository models,
                                      PlacementPreviewVerifier previewVerifier, ReservationAvailabilityQueryService availability,
                                      ReservationQuoteService quotes, ReservationLoadProperties loads,
                                      GuestSessions guests, EntityManager entityManager, ReservationSpacePolicy spacePolicy,
                                      @Value("${rampway.reservations.hold-minutes:15}") long holdMinutes) {
        this.members = members;
        this.stops = stops;
        this.segments = segments;
        this.reservations = reservations;
        this.passengers = passengers;
        this.reservationVehicles = reservationVehicles;
        this.vehicles = vehicles;
        this.models = models;
        this.previewVerifier = previewVerifier;
        this.availability = availability;
        this.quotes = quotes;
        this.loads = loads;
        this.guests = guests;
        this.entityManager = entityManager;
        this.spacePolicy = spacePolicy;
        if (holdMinutes <= 0) {
            throw new IllegalArgumentException("예약 대기 시간은 1분 이상이어야 합니다.");
        }
        this.holdDuration = Duration.ofMinutes(holdMinutes);
    }

    // 구간 잠금, 수용량과 배치 판정 재검증, 예약 저장을 하나의 트랜잭션으로 묶는다.
    @Transactional
    public ReservationDtos.Created create(SessionPrincipal actor, ReservationDtos.Create request) {
        String email = verifiedBookerEmail(actor);
        var route = lockRoute(route(request));
        var prepared = prepare(actor, request, route);
        spacePolicy.requireOnlineOpen(route.voyageId());
        var reservation = save(actor, email, prepared, prepared.expiresAt(), null);
        var guestToken = actor.role() == Role.GUEST ? guests.consumeCreate(actor, reservation.getId()) : null;
        return created(reservation, prepared, prepared.expiresAt(), guestToken);
    }

    // 두 편을 같은 순서로 잠그고 수용량과 운임을 모두 확인한 뒤 한 트랜잭션에서 저장한다.
    @Transactional
    public ReservationDtos.RoundTripCreated createRoundTrip(SessionPrincipal actor, ReservationDtos.RoundTripRequest request) {
        String email = verifiedBookerEmail(actor);
        var outbound = route(request.outbound());
        var inbound = route(request.inbound());
        if (!requireText(request.outbound().booker().name()).equals(requireText(request.inbound().booker().name()))
                || !requireText(request.outbound().booker().phoneNumber()).equals(requireText(request.inbound().booker().phoneNumber()))
                || (request.outbound().previewId() != null && request.outbound().previewId().equals(request.inbound().previewId()))) {
            throw invalidInput();
        }
        // 잠금 순서는 사용자가 선택한 편도 순서와 관계없이 항차 ID와 구간 순서로 고정한다.
        List.of(outbound, inbound).stream().sorted(Comparator.comparing(LegRoute::voyageId).thenComparingInt(LegRoute::from))
                .forEach(this::lockRoute);
        if (!Objects.equals(outbound.boarding().getPortId(), inbound.alighting().getPortId())
                || !Objects.equals(outbound.alighting().getPortId(), inbound.boarding().getPortId())
                || outbound.alighting().getScheduledArrivalAt() == null || inbound.boarding().getScheduledDepartureAt() == null
                || !inbound.boarding().getScheduledDepartureAt().isAfter(outbound.alighting().getScheduledArrivalAt())
                || (outbound.voyageId().equals(inbound.voyageId()) && outbound.to() > inbound.from())) {
            throw invalidInput();
        }
        var first = prepare(actor, request.outbound(), outbound);
        var second = prepare(actor, request.inbound(), inbound);
        Instant expires = first.expiresAt().isBefore(second.expiresAt()) ? first.expiresAt() : second.expiresAt();
        if (!expires.isAfter(Instant.now())) throw capacityChanged();

        spacePolicy.requireOnlineOpen(outbound.voyageId());
        spacePolicy.requireOnlineOpen(inbound.voyageId());
        var root = save(actor, email, first, expires, null);
        var returning = save(actor, email, second, expires, root.getId());
        // CREATE 인증을 두 번 소비하지 않고 왕복 주문을 대표하는 예약의 MANAGE 토큰을 발급한다.
        var guestToken = actor.role() == Role.GUEST ? guests.consumeCreate(actor, root.getId()) : null;
        return new ReservationDtos.RoundTripCreated(root.getId(), created(root, first, expires, null),
                created(returning, second, expires, null), Math.addExact(first.total(), second.total()), expires, guestToken);
    }

    private LegRoute route(ReservationDtos.Create request) {
        var leg = request.leg();
        var boarding = requireStop(leg.voyageId(), leg.boardingStopId());
        var alighting = requireStop(leg.voyageId(), leg.alightingStopId());
        int from = boarding.getStopOrder();
        int to = alighting.getStopOrder();
        if (from >= to) {
            throw invalidInput();
        }
        return new LegRoute(leg.voyageId(), boarding, alighting, from, to);
    }

    // 다른 예약에서 같은 구간을 처리 중이면 커밋까지 기다린 뒤 최신 기항지를 확인한다.
    private LegRoute lockRoute(LegRoute route) {
        if (segments.lockBookingSegments(route.voyageId(), route.from(), route.to()).size() != route.to() - route.from()) {
            throw capacityChanged();
        }

        var boarding = route.boarding();
        var alighting = route.alighting();
        entityManager.refresh(boarding);
        entityManager.refresh(alighting);
        if (!Objects.equals(boarding.getVoyageId(), route.voyageId())
                || !Objects.equals(alighting.getVoyageId(), route.voyageId())
                || boarding.getStopOrder() != route.from() || alighting.getStopOrder() != route.to()) {
            throw capacityChanged();
        }
        return route;
    }

    // 잠긴 구간의 수용량·AI 판정·운임을 검증하며, 이 단계에서는 예약 행을 쓰지 않는다.
    private PreparedLeg prepare(SessionPrincipal actor, ReservationDtos.Create request, LegRoute route) {
        BookingVehicle vehicle = request.vehicles().isEmpty() ? null : resolveVehicle(actor, request);
        var boarding = route.boarding();
        var alighting = route.alighting();
        var leg = request.leg();

        // 사전 조회 결과를 재사용하지 않고 잠금 상태에서 최신 여객 수와 총중량을 계산한다.
        var availabilityRequest = new AvailabilityRequest(
                leg.voyageId(), leg.boardingStopId(), leg.alightingStopId(), request.passengers().size(),
                vehicle == null ? 0 : 1, vehicle == null ? null : vehicle.model().getId());
        var latest = availability.getAvailability(availabilityRequest);
        if (!latest.available()) {
            if ("SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED".equals(latest.failureReason())) {
                throw new ApiException(ErrorCode.SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED);
            }
            throw capacityChanged();
        }

        // 고객이 견적 화면에서 본 금액 대신 현재 활성 운임을 다시 읽는다.
        var charges = quotes.pricePassengers(boarding.getPortId(), alighting.getPortId(),
                request.passengers().stream().map(ReservationDtos.PassengerInput::passengerType).toList());
        var fareSnapshot = JsonNodeFactory.instance.objectNode();
        var passengerLines = fareSnapshot.putArray("passengers");
        long total = 0;
        for (var charge : charges) {
            total = Math.addExact(total, charge.amount());
            passengerLines.addObject().put("fareId", charge.fareId())
                    .put("category", charge.category()).put("amount", charge.amount());
        }
        var policyRequest = vehicle == null ? availabilityRequest : new AvailabilityRequest(leg.voyageId(),
                leg.boardingStopId(), leg.alightingStopId(), request.passengers().size(), 1,
                vehicle.model().getId(), vehicle.input().plateNumber(), vehicle.savedVehicleId());
        var space = spacePolicy.inspect(actor, policyRequest, latest);
        if (space != null && "VEHICLE_GROUP_SEGMENT_LIMIT".equals(space.failureReason())) {
            throw new ApiException(ErrorCode.VEHICLE_GROUP_SEGMENT_LIMIT);
        }
        if (space != null && "VEHICLE_CHANGE_SPACE_HELD".equals(space.failureReason())) {
            throw new ApiException(ErrorCode.VEHICLE_CHANGE_SPACE_HELD);
        }
        if (space != null && space.allowedSpacePools().isEmpty()) throw capacityChanged();
        String allocatedPool = null;
        ReservationQuoteService.VehicleCharge vehicleCharge = null;
        if (vehicle != null) {
            vehicleCharge = quotes.priceVehicle(boarding.getPortId(), alighting.getPortId(), vehicle.model(), vehicle.input().rate());
            // 구간을 잠근 상태에서 다시 사용한 판정과 최신 입력에 맞지 않는 판정을 거절한다.
            allocatedPool = verifyPlacement(request, vehicle, space);
            total = Math.addExact(total, vehicleCharge.amount());
            fareSnapshot.put("placementPreviewId", request.previewId());
            fareSnapshot.putObject("vehicle").put("fareId", vehicleCharge.fareId())
                    .put("vehicleModelId", vehicle.model().getId()).put("amount", vehicleCharge.amount());
        }
        fareSnapshot.put("totalAmount", total);

        // 결제 대기 예약은 설정된 유효 시간 동안만 점유량에 포함한다.
        Instant now = Instant.now();
        Instant expiresAt = now.plus(holdDuration);
        // 온라인 접수 마감은 이미 확보한 결제 대기 시간을 줄이지 않는다.
        Instant deadline = boarding.getBoardingDeadlineAt();
        Instant departure = boarding.getScheduledDepartureAt();
        if (departure != null && (deadline == null || departure.isBefore(deadline))) deadline = departure;
        if (deadline != null && deadline.isBefore(expiresAt)) {
            expiresAt = deadline;
        }
        if (!expiresAt.isAfter(now)) {
            throw capacityChanged();
        }

        return new PreparedLeg(request, route, charges, vehicle, vehicleCharge, fareSnapshot, total, expiresAt, allocatedPool, space == null ? null : space.resident(),
                space == null ? null : space.whitelist());
    }

    private Reservation save(SessionPrincipal actor, String email, PreparedLeg prepared, Instant expiresAt, Long rootId) {
        var request = prepared.request();
        var vehicle = prepared.vehicle();
        var vehicleCharge = prepared.vehicleCharge();
        Long memberId = actor.role() == Role.USER ? actor.memberId() : null;
        var draft = new Reservation("RW-" + UUID.randomUUID(), memberId,
                prepared.route().boarding(), prepared.route().alighting(), requireText(request.booker().name()),
                requireText(request.booker().phoneNumber()), email, prepared.total(), expiresAt,
                "ONLINE", memberId, prepared.snapshot());
        if (rootId != null) draft.linkReturnLeg(rootId);
        if (prepared.resident() != null) {
            draft.recordResidentVerification(prepared.resident().verifiedAt(), prepared.resident().verifiedBy());
        }
        var reservation = reservations.save(draft);

        // 예약 번호와 여객별 운임을 같은 트랜잭션에 기록한다.
        var rows = new ArrayList<Passenger>();
        for (int index = 0; index < request.passengers().size(); index++) {
            var input = request.passengers().get(index);
            var charge = prepared.charges().get(index);
            rows.add(new Passenger(reservation.getId(), charge.fareId(), requireText(input.name()),
                    input.birthDate(), charge.category(), loads.passengerWeightKg(), charge.amount()));
        }
        var savedPassengers = passengers.saveAll(rows);
        if (vehicle != null) {
            // 서버가 저장한 여객 ID를 통해 요청의 운전자 인덱스를 실제 운전자와 연결한다.
            var row = new ReservationVehicle(reservation, vehicle.savedVehicleId(),
                    savedPassengers.get(vehicle.input().driverPassengerIndex()).getId(), vehicleCharge.fareId(),
                    vehicle.plate(), vehicle.specs(), vehicleCharge.amount());
            row.allocateSpace(prepared.allocatedPool());
            if ("WHITELIST".equals(prepared.allocatedPool())) {
                row.recordWhitelistVerification(prepared.whitelist().vehicleId(), Instant.now());
            }
            reservationVehicles.save(row);
        }

        return reservation;
    }

    private ReservationDtos.Created created(Reservation reservation, PreparedLeg prepared, Instant expiresAt,
                                            AuthDtos.GuestToken guestToken) {
        return new ReservationDtos.Created(reservation.getId(), reservation.getReservationNumber(),
                ReservationDtos.ReservationStatus.PENDING, prepared.total(), expiresAt, guestToken);
    }

    private record LegRoute(Long voyageId, VoyageStop boarding, VoyageStop alighting, int from, int to) {}
    private record PreparedLeg(ReservationDtos.Create request, LegRoute route,
                               List<ReservationQuoteService.PassengerCharge> charges, BookingVehicle vehicle,
                               ReservationQuoteService.VehicleCharge vehicleCharge,
                               com.fasterxml.jackson.databind.JsonNode snapshot, long total, Instant expiresAt, String allocatedPool, ReservationSpacePolicy.Resident resident, ReservationSpacePolicy.Whitelist whitelist) {}

    // 저장 차량을 선택했으면 본인 차량인지 확인하고, 모델 규격과 중량은 서버 값으로 고정한다.
    private BookingVehicle resolveVehicle(SessionPrincipal actor, ReservationDtos.Create request) {
        if (request.previewId() == null || request.vehicles().size() != 1) {
            throw PlacementPreviewVerifier.invalid();
        }
        var input = request.vehicles().getFirst();
        if (input.driverPassengerIndex() == null || input.driverPassengerIndex() < 0
                || input.driverPassengerIndex() >= request.passengers().size()) {
            throw invalidInput();
        }
        String plate = VehicleService.normalizePlate(input.plateNumber());
        Long modelId = input.vehicleModelId();
        if (input.savedVehicleId() != null) {
            if (actor.role() != Role.USER) {
                throw ApiException.forbidden();
            }
            var saved = vehicles.findByIdAndMemberIdAndDeletedAtIsNull(input.savedVehicleId(), actor.memberId())
                    .orElseThrow(this::invalidInput);
            if (!plate.equals(saved.getPlateNumber()) || (modelId != null && !modelId.equals(saved.getVehicleModelId()))) {
                throw invalidInput();
            }
            modelId = saved.getVehicleModelId();
        }
        if (modelId == null) {
            throw invalidInput();
        }
        VehicleModel model = models.findById(modelId).orElseThrow(this::invalidInput);
        // 예약 시점의 DB 최대 중량을 저장한다. 계근 후 수용량 집계에는 실측값이 우선한다.
        var weight = model.getMaxWeightKg();
        if (weight == null || weight.signum() <= 0 || !positive(model.getLengthMm()) || !positive(model.getWidthMm())
                || !positive(model.getHeightMm()) || model.getVehicleType() == null) {
            throw new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
        }
        var specs = new ReservationVehicle.Specifications(model.getVehicleType(), model.getLengthMm(),
                model.getWidthMm(), model.getHeightMm(), weight, "API");
        return new BookingVehicle(input, input.savedVehicleId(), plate, model, specs);
    }

    private boolean positive(Integer value) {
        return value != null && value > 0;
    }

    private String verifyPlacement(ReservationDtos.Create request, BookingVehicle vehicle, ReservationSpacePolicy.Context space) {
        if (reservations.existsByPlacementPreviewId(request.previewId())) {
            throw PlacementPreviewVerifier.invalid();
        }
        var leg = request.leg();
        var specs = vehicle.specs();
        var verification = space == null
                ? new PlacementPreviewVerifier.Request(request.previewId(), leg.voyageId(), leg.boardingStopId(),
                    leg.alightingStopId(), vehicle.model().getId(), specs.lengthMm(), specs.widthMm(), specs.heightMm(), specs.weightKg())
                : new PlacementPreviewVerifier.Request(request.previewId(), leg.voyageId(), leg.boardingStopId(),
                    leg.alightingStopId(), vehicle.model().getId(), specs.lengthMm(), specs.widthMm(), specs.heightMm(), specs.weightKg(),
                    space.inputFingerprint(), space.allowedSpacePools(), space.segmentRevisions());
        return previewVerifier.verify(verification);
    }

    // 검증된 운전자 선택과 서버 차량 규격을 예약 저장 단계까지 유지한다.
    private record BookingVehicle(ReservationDtos.VehicleInput input, Long savedVehicleId, String plate,
                                  VehicleModel model, ReservationVehicle.Specifications specs) {}

    // 회원 ID와 예약 이메일은 세션 및 DB에서 결정한다.
    private String verifiedBookerEmail(SessionPrincipal actor) {
        if (actor == null) {
            throw ApiException.unauthorized();
        }
        if (actor.role() == Role.USER && actor.memberId() != null) {
            return members.lockById(actor.memberId())
                    .filter(member -> "ACTIVE".equals(member.getStatus()) && member.getDeletedAt() == null)
                    .orElseThrow(ApiException::unauthorized).getEmail();
        }
        if (actor.role() == Role.GUEST && "CREATE".equals(actor.guestPurpose())
                && actor.email() != null && actor.sessionId() != null) {
            return actor.email();
        }
        throw ApiException.forbidden();
    }

    // 다른 항차의 기항지 ID를 섞어 보내면 잠금을 걸기 전에 거절한다.
    private VoyageStop requireStop(Long voyageId, Long stopId) {
        return stops.findById(stopId).filter(stop -> Objects.equals(stop.getVoyageId(), voyageId))
                .orElseThrow(this::invalidInput);
    }

    private String requireText(String value) {
        if (value == null || value.isBlank()) {
            throw invalidInput();
        }
        return value.strip();
    }

    private ApiException invalidInput() {
        return new ApiException(ErrorCode.INVALID_INPUT, "예약 정보를 확인해 주세요.");
    }

    private ApiException capacityChanged() {
        return new ApiException(ErrorCode.RESERVATION_CAPACITY_CHANGED, "현재 조건으로 예약할 수 없습니다. 예약 가능 여부를 다시 확인해 주세요.");
    }
}
