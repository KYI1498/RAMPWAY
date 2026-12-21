package com.project.rampway.placement.admin.service;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Optional;

// 담당 선박의 제원·갑판·유효 예약 차량을 모아 AI 추천과 배치 검증에 사용할 입력을 구성한다.
@Service
public class PlacementInputService {
    private final VoyageStopRepository stops;
    private final VoyageSegmentRepository segments;
    private final VoyageRepository voyages;
    private final VesselRepository vessels;
    private final VesselDeckRepository decks;
    private final VesselAssignmentRepository assignments;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final JpaJson json;
    private final ObjectMapper mapper;

    public PlacementInputService(
            VoyageStopRepository stops,
            VoyageSegmentRepository segments,
            VoyageRepository voyages,
            VesselRepository vessels,
            VesselDeckRepository decks,
            VesselAssignmentRepository assignments,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            JpaJson json,
            ObjectMapper mapper) {
        this.stops = stops;
        this.segments = segments;
        this.voyages = voyages;
        this.vessels = vessels;
        this.decks = decks;
        this.assignments = assignments;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.json = json;
        this.mapper = mapper;
    }

    // 활성 선박 배정에 속한 기항지와 배치 변경 가능 상태를 조회한다.
    public Optional<StopScope> findAssignedStop(long actor, long stop, boolean lock) {
        return stops.findById(stop)
                .flatMap(
                        s ->
                                (lock
                                                ? voyages.findByIdForUpdate(s.getVoyageId())
                                                : voyages.findById(s.getVoyageId()))
                                        .filter(
                                                v ->
                                                        assignments
                                                                .existsByMemberIdAndVesselIdAndEndedAtIsNull(
                                                                        actor, v.getVesselId()))
                                        .map(
                                                v ->
                                                        new StopScope(
                                                                s.getId(),
                                                                v.getId(),
                                                                v.getVesselId(),
                                                                s.getStopOrder(),
                                                                !List.of(
                                                                                        "DEPARTED",
                                                                                        "COMPLETED",
                                                                                        "CANCELLED")
                                                                                .contains(
                                                                                        s
                                                                                                .getStatus())
                                                                        && !List.of(
                                                                                        "COMPLETED",
                                                                                        "CANCELLED")
                                                                                .contains(
                                                                                        v
                                                                                                .getStatus()))));
    }

    // 배치 입력에 사용할 선박 제원을 조회한다.
    public JsonNode findVessel(long id) {
        return json.view(vessels.findById(id).orElseThrow());
    }

    // 선박·갑판 구성이 배치 저장 중 바뀌지 않도록 관련 행을 잠근다.
    public void lockLayout(long id) {
        vessels.findByIdForUpdate(id).orElseThrow();
        decks.findByVesselId(id).forEach(d -> decks.findByIdForUpdate(d.getId()).orElseThrow());
    }

    // 배치 생성 최종 스냅샷을 예약 쓰기와 직렬화하도록 현재 기항지 출항 구간을 잠근다.
    public void lockCurrentStopSegment(long voyage, int stopOrder) {
        segments.lockCurrentStopSegment(voyage, stopOrder);
    }

    // 배치안이 같은 트랜잭션에서 저장된 뒤 현재 구간의 미사용 화이트리스트 면적만 개방한다.
    public void releaseCurrentStopWhitelist(long voyage, int stopOrder, long actor, String reason) {
        segments.lockCurrentStopSegment(voyage, stopOrder).ifPresent(segment -> {
            if (segment.getWhitelistReleasedAt() == null)
                segment.recordWhitelistRelease(
                        java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS), actor, reason);
        });
    }

    // 기항지 이후 유효한 예약 차량에 구간 순서·실측 우선 중량을 연결한다.
    public List<JsonNode> findVehicles(long voyage, int order) {
        var bookings =
                reservations.findByVoyageId(voyage).stream()
                        .filter(
                                r ->
                                        List.of("CONFIRMED", "PARTIALLY_CANCELLED")
                                                        .contains(r.getStatus())
                                                && r.getAlightingStopOrder() >= order)
                        .collect(java.util.stream.Collectors.toMap(r -> r.getId(), r -> r));
        return vehicles.findByVoyageId(voyage).stream()
                .filter(
                        v ->
                                bookings.containsKey(v.getReservationId())
                                        && List.of("RESERVED", "CHECKED_IN", "LOADED")
                                                .contains(v.getStatus()))
                .sorted(java.util.Comparator.comparingLong(v -> v.getId()))
                .map(
                        v -> {
                            var result = (tools.jackson.databind.node.ObjectNode) json.view(v);
                            var booking = bookings.get(v.getReservationId());
                            result.put("boardingStopOrder", booking.getBoardingStopOrder());
                            result.put("alightingStopOrder", booking.getAlightingStopOrder());
                            result.set(
                                    "weightKg",
                                    mapper.valueToTree(
                                            v.getActualWeightKg() == null
                                                    ? v.getWeightKg()
                                                    : v.getActualWeightKg()));
                            return (JsonNode) result;
                        })
                .toList();
    }

    // 배치 대상 선박에서 ACTIVE인 갑판만 조회한다.
    public List<JsonNode> findActiveDecks(long id) {
        return decks.findByVesselId(id).stream()
                .filter(d -> "ACTIVE".equals(d.getStatus()))
                .map(json::view)
                .toList();
    }

    // V7.4는 전체 방문 순서와 전체 예약 manifest를 입력으로 받는다.
    public List<JsonNode> findRoute(long voyage) {
        return stops.findByVoyageIdOrderByStopOrderAsc(voyage).stream()
                .map(json::view)
                .toList();
    }

    public record StopScope(long id, long voyage, long vessel, int order, boolean writable) {}
}
