package com.project.rampway.members.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.dashboard.admin.service.AdminDashboardService;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.entity.VoyageStop;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import java.time.LocalDate;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

// 최고 관리자 화면에 전체 운영 집계와 상태별 운항 목록을 제공한다.
@Service
@Transactional(readOnly = true)
public class SuperAdminOverview {
    private final VoyageRepository voyages;
    private final AdminDashboardService dashboards;
    private final VoyageStopRepository stops;
    private final VesselRepository vessels;
    private final ReservationRepository reservations;

    public SuperAdminOverview(VoyageRepository voyages, AdminDashboardService dashboards,
            VoyageStopRepository stops, VesselRepository vessels, ReservationRepository reservations) {
        this.voyages = voyages;
        this.dashboards = dashboards;
        this.stops = stops;
        this.vessels = vessels;
        this.reservations = reservations;
    }

    // 최고 관리자 화면에 공통 운영 집계를 제공한다.
    public AdminDashboardService.DashboardSummary summary(long actor) {
        return dashboards.summary(actor);
    }

    // 최고 관리자가 상태별 전체 운항 목록을 페이지 조회한다.
    public AdminPage<Map<String, Object>> voyages(String status, String keyword,
            LocalDate dateFrom, LocalDate dateTo, Long vesselId, int page, int size) {
        if (dateFrom != null && dateTo != null && dateFrom.isAfter(dateTo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "시작일은 종료일보다 늦을 수 없습니다.");
        }
        String term = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        var result = voyages.findAll(
                                (r, q, cb) -> {
                                    var filters = new ArrayList<jakarta.persistence.criteria.Predicate>();
                                    if (status != null && !status.isBlank()) filters.add(cb.equal(r.get("status"), status));
                                    if (dateFrom != null) filters.add(cb.greaterThanOrEqualTo(r.get("operationDate"), dateFrom));
                                    if (dateTo != null) filters.add(cb.lessThanOrEqualTo(r.get("operationDate"), dateTo));
                                    if (vesselId != null) filters.add(cb.equal(r.get("vesselId"), vesselId));
                                    if (!term.isBlank()) {
                                        String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                                        var vessel = r.join("vesselIdReference", jakarta.persistence.criteria.JoinType.LEFT);
                                        var portMatch = q.subquery(Long.class);
                                        var stop = portMatch.from(VoyageStop.class);
                                        var port = stop.join("portIdReference");
                                        portMatch.select(stop.get("id")).where(
                                                cb.equal(stop.get("voyageId"), r.get("id")),
                                                cb.or(cb.like(cb.lower(port.get("name")), pattern, '!'),
                                                      cb.like(cb.lower(port.get("portCode")), pattern, '!')));
                                        filters.add(cb.or(
                                                cb.like(cb.lower(r.get("voyageNumber")), pattern, '!'),
                                                cb.like(r.get("id").as(String.class), pattern, '!'),
                                                cb.like(cb.lower(vessel.get("name")), pattern, '!'),
                                                cb.like(cb.lower(vessel.get("vesselCode")), pattern, '!'),
                                                cb.exists(portMatch)));
                                    }
                                    return cb.and(filters.toArray(jakarta.persistence.criteria.Predicate[]::new));
                                },
                                PageRequest.of(
                                        page,
                                        size,
                                                Sort.by(Sort.Direction.DESC, "scheduledDepartureAt", "id")));
        var ids = result.getContent().stream().map(v -> v.getId()).toList();
        if (ids.isEmpty()) return AdminPage.from(result.map(v -> Map.<String, Object>of()));
        var vesselIds = result.getContent().stream().map(v -> v.getVesselId()).distinct().toList();
        var names = new HashMap<Long, String>();
        vessels.findAllById(vesselIds).forEach(v -> names.put(v.getId(), v.getName()));
        var stopMap = stops.findByVoyageIdInOrderByVoyageIdAscStopOrderAsc(ids).stream()
                .collect(java.util.stream.Collectors.groupingBy(VoyageStop::getVoyageId));
        var counts = new HashMap<Long, Long>();
        reservations.countConfirmedByVoyageIds(ids).forEach(row -> counts.put((Long) row[0], (Long) row[1]));
        return AdminPage.from(result.map(v -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("voyageId", v.getId());
            row.put("voyageNumber", v.getVoyageNumber());
            row.put("vesselId", v.getVesselId());
            row.put("vesselName", names.get(v.getVesselId()));
            row.put("operationDate", v.getOperationDate());
            row.put("status", v.getStatus());
            row.put("scheduledDepartureAt", v.getScheduledDepartureAt());
            row.put("scheduledArrivalAt", v.getScheduledArrivalAt());
            row.put("confirmedBookingCount", counts.getOrDefault(v.getId(), 0L));
            var routeStops = stopMap.getOrDefault(v.getId(), List.of());
            row.put("departurePortName", routeStops.isEmpty() ? null : routeStops.getFirst().getPortIdReference().getName());
            row.put("arrivalPortName", routeStops.isEmpty() ? null : routeStops.getLast().getPortIdReference().getName());
            return row;
        }));
    }
}
