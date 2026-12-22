package com.project.rampway.members.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.dashboard.admin.service.AdminDashboardService;
import com.project.rampway.voyages.repository.VoyageRepository;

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

    public SuperAdminOverview(VoyageRepository voyages, AdminDashboardService dashboards) {
        this.voyages = voyages;
        this.dashboards = dashboards;
    }

    // 최고 관리자 화면에 공통 운영 집계를 제공한다.
    public AdminDashboardService.DashboardSummary summary(long actor) {
        return dashboards.summary(actor);
    }

    // 최고 관리자가 상태별 전체 운항 목록을 페이지 조회한다.
    public AdminPage<Map<String, Object>> voyages(String status, String keyword, int page, int size) {
        String term = keyword == null ? "" : keyword.strip().toLowerCase(Locale.ROOT);
        return AdminPage.from(
                voyages.findAll(
                                (r, q, cb) -> {
                                    var filters = new ArrayList<jakarta.persistence.criteria.Predicate>();
                                    if (status != null) filters.add(cb.equal(r.get("status"), status));
                                    if (!term.isBlank()) {
                                        String pattern = "%" + term.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
                                        filters.add(cb.or(
                                                cb.like(cb.lower(r.get("voyageNumber")), pattern, '!'),
                                                cb.like(r.get("id").as(String.class), "%" + term + "%")));
                                    }
                                    return cb.and(filters.toArray(jakarta.persistence.criteria.Predicate[]::new));
                                },
                                PageRequest.of(
                                        page,
                                        size,
                                        Sort.by(Sort.Direction.DESC, "scheduledDepartureAt", "id")))
                        .map(
                                v -> {
                                    Map<String, Object> result = new LinkedHashMap<>();
                                    result.put("voyageId", v.getId());
                                    result.put("voyageNumber", v.getVoyageNumber());
                                    result.put("vesselId", v.getVesselId());
                                    result.put("operationDate", v.getOperationDate());
                                    result.put("status", v.getStatus());
                                    result.put("scheduledDepartureAt", v.getScheduledDepartureAt());
                                    result.put("scheduledArrivalAt", v.getScheduledArrivalAt());
                                    return result;
                                }));
    }
}
