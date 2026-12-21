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
    private final com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository aggregates;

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
            ObjectMapper mapper,
            com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository aggregates) {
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
        this.aggregates = aggregates;
    }

    // 활성 배정으로 운항 범위를 제한해 현재·다음 기항지, 예약 채널, 선적·실측 중량·갑판 점유 면적을 집계한다.
    public AdminPage<JsonNode> list(long actor, LocalDate day, int page, int size) {
        var role = scopes.role(actor);
        var selected =
                voyages.findAll(
                        (r, q, cb) ->
                                cb.and(
                                        day == null
                                                ? cb.conjunction()
                                                : cb.equal(r.get("operationDate"), day),
                                        scope(role, actor, r, q, cb)),
                        PageRequest.of(
                                page, size, Sort.by(Sort.Direction.DESC, "operationDate", "id")));
        // 현재 페이지의 항차만 한 번에 집계한다.
        var ids = selected.getContent().stream().map(v -> v.getId()).toList();
        var ships = vessels.findAllById(selected.getContent().stream().map(v -> v.getVesselId()).distinct().toList())
                .stream().collect(java.util.stream.Collectors.toMap(v -> v.getId(), v -> v));
        var stopMap = ids.isEmpty() ? Map.<Long, List<VoyageStop>>of() : stops.findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(ids)
                .stream().collect(java.util.stream.Collectors.groupingBy(VoyageStop::getVoyageId));
        var deckMap = ships.isEmpty() ? Map.<Long, List<com.project.rampway.vessels.entity.VesselDeck>>of()
                : decks.findByVesselIdIn(ships.keySet()).stream()
                    .collect(java.util.stream.Collectors.groupingBy(d -> d.getVesselId()));
        var totals = aggregates.voyages(ids);
        var areas = aggregates.deckAreas(ids);
        return AdminPage.from(
                selected.map(
                        v -> {
                            var ship = ships.get(v.getVesselId());
                            var n =
                                    mapper.createObjectNode()
                                            .put("voyageId", v.getId())
                                            .put("voyageNumber", v.getVoyageNumber())
                                            .put("vesselId", ship.getId())
                                            .put("vesselName", ship.getName())
                                            .put("status", v.getStatus())
                                            .put("operationDate", v.getOperationDate().toString());
                            var ordered = stopMap.getOrDefault(v.getId(), List.of());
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
                            var total = totals.getOrDefault(v.getId(),
                                    new com.project.rampway.dashboard.admin.repository.DashboardAggregateRepository.VoyageTotals(
                                            0, 0, 0, 0, 0, BigDecimal.ZERO));
                            n.putObject("reservations").put("online", total.online()).put("onsite", total.onsite());
                            n.putObject("vehicles").put("waiting", total.waiting()).put("loaded", total.loaded())
                                    .put("unloaded", total.unloaded()).put("actualWeightKg", total.actualWeightKg());
                            var deckRows = n.putArray("decks");
                            deckMap.getOrDefault(ship.getId(), List.of()).stream().filter(d -> "ACTIVE".equals(d.getStatus()))
                                    .sorted(Comparator.comparing(d -> d.getDeckLevel(), Comparator.nullsLast(Comparator.naturalOrder())))
                                    .forEach(d -> deckRows.addObject().put("deckId", d.getId())
                                            .put("nominalAreaMm2", (long) d.getLengthMm() * d.getWidthMm())
                                            .put("occupiedAreaMm2", areas.getOrDefault(v.getId(), Map.of()).getOrDefault(d.getId(), 0L)));
                            return (JsonNode) n;
                        }));
    }

    // 담당자별 접근 범위를 DB 서브쿼리로 적용한다.
    private jakarta.persistence.criteria.Predicate scope(AdminRole role, long actor,
            jakarta.persistence.criteria.Root<com.project.rampway.voyages.entity.Voyage> voyage,
            jakarta.persistence.criteria.CriteriaQuery<?> query, jakarta.persistence.criteria.CriteriaBuilder cb) {
        if (role == AdminRole.SUPER_ADMIN) return cb.conjunction();
        if (role == AdminRole.VESSEL_MANAGER) {
            var sub = query.subquery(Long.class);
            var a = sub.from(com.project.rampway.members.entity.VesselAssignment.class);
            sub.select(a.get("vesselId")).where(cb.equal(a.get("memberId"), actor), cb.isNull(a.get("endedAt")));
            return voyage.get("vesselId").in(sub);
        }
        if (role == AdminRole.FIELD_MANAGER) {
            var sub = query.subquery(Long.class);
            var a = sub.from(com.project.rampway.members.entity.StopAssignment.class);
            var stop = sub.from(VoyageStop.class);
            sub.select(stop.get("voyageId")).where(cb.equal(a.get("voyageStopId"), stop.get("id")),
                    cb.equal(a.get("memberId"), actor), cb.isNull(a.get("endedAt")));
            return voyage.get("id").in(sub);
        }
        return cb.disjunction();
    }

    private JsonNode stop(VoyageStop s) {
        return mapper.createObjectNode()
                .put("voyageStopId", s.getId())
                .put("portId", s.getPortId())
                .put("stopOrder", s.getStopOrder())
                .put("status", s.getStatus());
    }
}
