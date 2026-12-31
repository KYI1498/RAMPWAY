package com.project.rampway.reservations.service;

import com.project.rampway.placement.entity.PlacementPlan;
import com.project.rampway.placement.repository.PlacementPlanRepository;
import com.project.rampway.placement.repository.VehiclePlacementRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

// 항차별 승인 배치의 공개용 좌표와 마스킹 번호만 제공한다.
@Service
@Transactional(readOnly = true)
public class PublicVoyageDeckService {
    private final VoyageRepository voyages;
    private final PlacementPlanRepository plans;
    private final VehiclePlacementRepository placements;
    private final ReservationGuidanceService guidance;
    private final VoyageStopRepository stops;

    public PublicVoyageDeckService(VoyageRepository voyages, PlacementPlanRepository plans,
            VehiclePlacementRepository placements, ReservationGuidanceService guidance, VoyageStopRepository stops) {
        this.voyages = voyages; this.plans = plans; this.placements = placements; this.guidance = guidance;
        this.stops = stops;
    }

    public record DeckView(LocalDate operationDate, String vesselName, Integer stopOrder, String portName,
            String deckName, String status, ReservationGuidanceService.Position position,
            ReservationGuidanceService.DeckMap map, List<ReservationGuidanceService.PublicDeckVehicle> vehicles,
            Integer preferredStopOrder, String preferredPortName, String nextPortName) {}

    public List<DeckView> forVoyage(long id) {
        var voyage = voyages.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if ("CANCELLED".equals(voyage.getStatus())) return List.of();
        var route = stops.findByVoyageId(id).stream()
                .sorted(Comparator.comparingInt(s -> s.getStopOrder())).toList();
        // 실제 도착 기항지를 우선하고, 출항 뒤에는 다음 기항지를 안내한다.
        var preferred = route.stream().filter(s -> Set.of("ARRIVED", "BOARDING").contains(s.getStatus()))
                .findFirst().orElseGet(() -> {
                    int departed = route.stream().filter(s -> "DEPARTED".equals(s.getStatus()))
                            .mapToInt(s -> s.getStopOrder()).max().orElse(0);
                    return route.stream().filter(s -> s.getStopOrder() > departed).findFirst()
                            .orElse(route.isEmpty() ? null : route.getLast());
                });
        var latest = new LinkedHashMap<Long, PlacementPlan>();
        plans.findByVoyageId(id).stream()
                .filter(p -> "APPROVED".equals(p.getStatus()) && Set.of("FINAL", "REARRANGEMENT").contains(
                        Objects.toString(p.getExecutionMode(), "")) && p.getVoyageStopIdReference() != null)
                .sorted(Comparator.comparingInt((PlacementPlan p) -> p.getVoyageStopIdReference().getStopOrder())
                        .thenComparing(p -> p.getVersion(), Comparator.nullsLast(Comparator.reverseOrder())))
                .forEach(p -> latest.putIfAbsent(p.getVoyageStopId(), p));
        var result = new ArrayList<DeckView>();
        for (var plan : latest.values()) {
            var byDeck = new LinkedHashMap<Long, List<com.project.rampway.placement.entity.VehiclePlacement>>();
            for (var p : placements.findByPlacementPlanId(plan.getId())) {
                if (p.getXMm() == null || p.getYMm() == null || p.getVesselDeckIdReference() == null
                        || p.getReservationVehicleIdReference() == null) continue;
                byDeck.computeIfAbsent(p.getVesselDeckId(), key -> new ArrayList<>()).add(p);
            }
            var stop = plan.getVoyageStopIdReference();
            String nextPort = route.stream().filter(s -> s.getStopOrder() > stop.getStopOrder())
                    .findFirst().map(s -> s.getPortIdReference() == null ? null : s.getPortIdReference().getName())
                    .orElse(null);
            for (var group : byDeck.values()) {
                var first = group.getFirst();
                var deck = first.getVesselDeckIdReference();
                var map = guidance.map(deck, first.getLengthMm(), first.getWidthMm());
                if (map == null) continue;
                var cars = group.stream().map(p -> new ReservationGuidanceService.PublicDeckVehicle(
                        ReservationGuidanceService.maskPlate(p.getReservationVehicleIdReference().getPlateNumber()),
                        p.getLoadingOrder(), p.getUnloadingOrder(),
                        new ReservationGuidanceService.Position(p.getXMm(), p.getYMm(), p.getRotationDeg()),
                        p.getLengthMm(), p.getWidthMm(), false)).toList();
                result.add(new DeckView(voyage.getOperationDate(), voyage.getVesselIdReference() == null ? null
                        : voyage.getVesselIdReference().getName(), stop.getStopOrder(),
                        stop.getPortIdReference() == null ? null : stop.getPortIdReference().getName(),
                        deck.getDeckName(), "APPROVED", cars.getFirst().position(), map, cars,
                        preferred == null ? null : preferred.getStopOrder(),
                        preferred == null || preferred.getPortIdReference() == null ? null : preferred.getPortIdReference().getName(), nextPort));
            }
        }
        return result;
    }
}
