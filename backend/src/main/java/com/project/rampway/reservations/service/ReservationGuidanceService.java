package com.project.rampway.reservations.service;

import com.project.rampway.boarding.service.BoardingCallService;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.reservations.entity.Reservation;
import com.project.rampway.reservations.entity.ReservationVehicle;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;
import java.util.Comparator;
import java.util.List;
import java.util.ArrayList;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객 예약에 연결된 차량의 확정 배치와 현재 호출만 조회한다.
@Service
@Transactional(readOnly = true)
public class ReservationGuidanceService {
    private final ReservationQueryService reservations;
    private final ReservationVehicleRepository vehicles;
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final BoardingCallService calls;
    private final VoyageStopRepository stops;

    public ReservationGuidanceService(ReservationQueryService reservations, ReservationVehicleRepository vehicles,
            PlacementPlanRepository plans, VehiclePlacementRepository placements, BoardingCallService calls,
            VoyageStopRepository stops) {
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.plans = plans;
        this.placements = placements;
        this.calls = calls;
        this.stops = stops;
    }

    private record BookingVehicle(Reservation reservation, ReservationVehicle vehicle) {}

    private BookingVehicle find(SessionPrincipal actor, long reservationId, long vehicleId) {
        var reservation = reservations.findAuthorized(actor, reservationId, false);
        var vehicle = vehicles.findById(vehicleId)
                .filter(v -> reservationId == v.getReservationId())
                .orElseThrow(() -> new ApiException(com.project.rampway.common.exception.ErrorCode.RESERVATION_NOT_FOUND));
        return new BookingVehicle(reservation, vehicle);
    }

    public record Position(BigDecimal xMm, BigDecimal yMm, Integer rotationDeg) {}
    public record Point(BigDecimal x, BigDecimal y) {}
    public record DeckMap(List<Point> boundary, Integer vehicleLengthMm, Integer vehicleWidthMm, boolean longitudinalY) {}
    public record PreviousDeck(long placementPlanId, String deckName, Integer loadingOrder, Position position) {}
    public record RouteStop(Integer order, String portName) {}
    public record Deck(long reservationVehicleId, Long placementPlanId, String status, String deckName,
                       Integer loadingOrder, Integer unloadingOrder, Position position, Instant updatedAt,
                       DeckMap map, PreviousDeck previous, List<RouteStop> route) {
        public Deck(long vehicle, Long plan, String status, String deck, Integer loading, Integer unloading,
                    Position position, Instant updated, DeckMap map, PreviousDeck previous) {
            this(vehicle, plan, status, deck, loading, unloading, position, updated, map, previous, List.of());
        }
    }
    public record CallStatus(long reservationVehicleId, String phase, Instant calledAt, Instant nextAt) {}

    public Deck deck(SessionPrincipal actor, long reservationId, long vehicleId) {
        var booking = find(actor, reservationId, vehicleId);
        var deck = deckForBooking(booking);
        // 인증된 예약의 승선지부터 하선지까지의 실제 기항지 순서만 제공한다.
        var reservation = booking.reservation();
        var route = stops.findByVoyageId(reservation.getVoyageId()).stream()
                .filter(s -> s.getStopOrder() >= reservation.getBoardingStopOrder()
                        && s.getStopOrder() <= reservation.getAlightingStopOrder())
                .sorted(Comparator.comparingInt(s -> s.getStopOrder()))
                .map(s -> new RouteStop(s.getStopOrder(), s.getPortIdReference() == null ? null : s.getPortIdReference().getName()))
                .toList();
        return new Deck(deck.reservationVehicleId(), deck.placementPlanId(), deck.status(), deck.deckName(),
                deck.loadingOrder(), deck.unloadingOrder(), deck.position(), deck.updatedAt(), deck.map(), deck.previous(), route);
    }

    // 공개 조회에도 동일한 확정 배치 기준을 적용한다.
    private Deck deckForBooking(BookingVehicle booking) {
        long vehicleId = booking.vehicle().getId();
        if (!Set.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(booking.reservation().getStatus())
                || "CANCELLED".equals(booking.vehicle().getStatus())
                || "NO_SHOW".equals(booking.vehicle().getStatus())) {
            return new Deck(vehicleId, null, "UNAVAILABLE", null, null, null, null, null, null, null);
        }
        var bookingStop = stops.findById(booking.reservation().getBoardingStopId()).orElseThrow();
        int currentOrder = bookingStop.getStopOrder();
        if ("LOADED".equals(booking.vehicle().getStatus())) {
            currentOrder = stops.findByVoyageId(booking.reservation().getVoyageId()).stream()
                    .filter(s -> s.getActualArrivalAt() != null && s.getStopOrder() >= bookingStop.getStopOrder())
                    .mapToInt(s -> s.getStopOrder()).max().orElse(currentOrder);
        }
        final int throughOrder = currentOrder;
        var plan = plans.findByVoyageId(booking.reservation().getVoyageId()).stream()
                .filter(p -> "APPROVED".equals(p.getStatus())
                        && ("FINAL".equals(p.getExecutionMode()) || "REARRANGEMENT".equals(p.getExecutionMode()))
                        && p.getVoyageStopIdReference() != null
                        && p.getVoyageStopIdReference().getStopOrder() >= bookingStop.getStopOrder()
                        && p.getVoyageStopIdReference().getStopOrder() <= throughOrder)
                .max(Comparator.comparingInt((com.project.rampway.placement.entity.PlacementPlan p) ->
                        p.getVoyageStopIdReference().getStopOrder()).thenComparingInt(p -> p.getVersion()));
        if (plan.isEmpty()) return new Deck(vehicleId, null, "PENDING", null, null, null, null, null, null, null);
        var placement = placements.findByPlacementPlanIdAndReservationVehicleId(plan.get().getId(), vehicleId);
        if (placement.isEmpty()) return new Deck(vehicleId, plan.get().getId(), "PENDING", null, null, null, null, null, null, null);
        var p = placement.get();
        var deck = p.getVesselDeckIdReference();
        return new Deck(vehicleId, plan.get().getId(), "APPROVED", deck == null ? null : deck.getDeckName(),
                p.getLoadingOrder(), p.getUnloadingOrder(),
                p.getXMm() == null || p.getYMm() == null ? null : new Position(p.getXMm(), p.getYMm(), p.getRotationDeg()),
                p.getUpdatedAt(), deck == null ? null : map(deck, p.getLengthMm(), p.getWidthMm()),
                previousDeck(booking.reservation().getVoyageId(), plan.get(), vehicleId));
    }

    public record PublicDeckVehicle(String maskedPlate, Integer loadingOrder, Integer unloadingOrder,
            Position position, Integer lengthMm, Integer widthMm, boolean selected) {}
    public record PublicDeck(java.time.LocalDate operationDate, String vesselName, String status,
            String deckName, Integer loadingOrder, Integer unloadingOrder, Position position, DeckMap map,
            List<PublicDeckVehicle> vehicles, String boardingPortName, String alightingPortName) {}

    static String maskPlate(String plate) {
        if (plate == null || plate.length() <= 4) return "****";
        return "*".repeat(plate.length() - 4) + plate.substring(plate.length() - 4);
    }

    // 공개 지도에는 같은 확정 계획·갑판의 좌표와 마스킹된 번호만 전달한다.
    private List<PublicDeckVehicle> publicMapVehicles(Deck deck) {
        if (!"APPROVED".equals(deck.status()) || deck.placementPlanId() == null) return List.of();
        var selected = placements.findByPlacementPlanIdAndReservationVehicleId(
                deck.placementPlanId(), deck.reservationVehicleId());
        if (selected.isEmpty()) return List.of();
        var deckId = selected.get().getVesselDeckId();
        return placements.findByPlacementPlanId(deck.placementPlanId()).stream()
                .filter(p -> deckId.equals(p.getVesselDeckId()) && p.getXMm() != null && p.getYMm() != null)
                .filter(p -> p.getReservationVehicleIdReference() != null)
                .map(p -> new PublicDeckVehicle(maskPlate(p.getReservationVehicleIdReference().getPlateNumber()),
                        p.getLoadingOrder(), p.getUnloadingOrder(), new Position(p.getXMm(), p.getYMm(), p.getRotationDeg()),
                        p.getLengthMm(), p.getWidthMm(), p.getReservationVehicleId().equals(deck.reservationVehicleId())))
                .toList();
    }

    // 번호판 완전 일치 결과에서 고객 및 예약 식별자는 반환하지 않는다.
    public List<PublicDeck> publicDeck(String plate) {
        String normalized = plate == null ? "" : plate.replaceAll("\\s+", "").toUpperCase(java.util.Locale.ROOT);
        if (!normalized.matches("[0-9가-힣A-Z]{5,12}")) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST, "차량번호를 확인해 주세요.");
        }
        var today = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Seoul"));
        return vehicles.findPublicDeckCandidates(normalized, today,
                        org.springframework.data.domain.PageRequest.of(0, 20)).stream()
                .map(v -> {
                    var reservation = v.getReservationIdReference();
                    var voyage = reservation.getVoyageIdReference();
                    var deck = deckForBooking(new BookingVehicle(reservation, v));
                    String boardingPort = stops.findById(reservation.getBoardingStopId())
                            .map(s -> s.getPortIdReference() == null ? null : s.getPortIdReference().getName()).orElse(null);
                    String alightingPort = stops.findById(reservation.getAlightingStopId())
                            .map(s -> s.getPortIdReference() == null ? null : s.getPortIdReference().getName()).orElse(null);
                    return new PublicDeck(voyage.getOperationDate(),
                            voyage.getVesselIdReference() == null ? null : voyage.getVesselIdReference().getName(),
                            deck.status(), deck.deckName(), deck.loadingOrder(), deck.unloadingOrder(),
                            deck.position(), deck.map(), publicMapVehicles(deck), boardingPort, alightingPort);
                }).toList();
    }

    private PreviousDeck previousDeck(long voyage, com.project.rampway.placement.entity.PlacementPlan current, long vehicle) {
        int order = current.getVoyageStopIdReference().getStopOrder();
        return plans.findByVoyageId(voyage).stream()
                .filter(p -> "APPROVED".equals(p.getStatus()) && p.getVoyageStopIdReference() != null
                        && ("FINAL".equals(p.getExecutionMode()) || "REARRANGEMENT".equals(p.getExecutionMode()))
                        && (p.getVoyageStopIdReference().getStopOrder() < order
                            || (p.getVoyageStopId().equals(current.getVoyageStopId()) && p.getVersion() < current.getVersion())))
                .sorted(Comparator.comparingInt((com.project.rampway.placement.entity.PlacementPlan p) ->
                        p.getVoyageStopIdReference().getStopOrder()).thenComparingInt(p -> p.getVersion()).reversed())
                .map(p -> placements.findByPlacementPlanIdAndReservationVehicleId(p.getId(), vehicle).orElse(null))
                .filter(p -> p != null && p.getXMm() != null && p.getYMm() != null)
                .map(p -> new PreviousDeck(p.getPlacementPlanId(), p.getVesselDeckIdReference() == null ? null
                        : p.getVesselDeckIdReference().getDeckName(), p.getLoadingOrder(),
                        new Position(p.getXMm(), p.getYMm(), p.getRotationDeg())))
                .findFirst().orElse(null);
    }

    DeckMap map(com.project.rampway.vessels.entity.VesselDeck deck, Integer length, Integer width) {
        var layout = deck.getLayoutData();
        if (layout == null || !layout.path("boundary").isArray()) return null;
        var points = new ArrayList<Point>();
        for (var pair : layout.path("boundary")) {
            if (!pair.isArray() || pair.size() < 2 || !pair.get(0).isNumber() || !pair.get(1).isNumber()) return null;
            points.add(new Point(pair.get(0).decimalValue(), pair.get(1).decimalValue()));
        }
        if (points.size() < 3) return null;
        boolean longitudinalY = "STERN_40".equals(layout.path("profile").asText());
        if (longitudinalY) {
            var min = points.stream().map(Point::x).min(BigDecimal::compareTo).orElseThrow();
            var max = points.stream().map(Point::x).max(BigDecimal::compareTo).orElseThrow();
            var offset = min.add(max).divide(BigDecimal.valueOf(2)).subtract(BigDecimal.valueOf(6400));
            points.replaceAll(p -> new Point(p.x().subtract(offset), p.y()));
        }
        return new DeckMap(points, length, width, longitudinalY);
    }

    public CallStatus call(SessionPrincipal actor, long reservationId, long vehicleId) {
        var booking = find(actor, reservationId, vehicleId);
        String status = booking.vehicle().getStatus();
        if (Set.of("LOADED", "UNLOADED", "NO_SHOW", "CANCELLED").contains(status))
            return new CallStatus(vehicleId, status, null, null);
        var current = calls.currentForGuidance(booking.reservation().getBoardingStopId()).current();
        if (current == null || current.vehicleId() != vehicleId)
            return new CallStatus(vehicleId, "NOT_CURRENTLY_CALLED", null, null);
        return new CallStatus(vehicleId, current.phase().name(), current.calledAt(), current.nextAt());
    }
}
