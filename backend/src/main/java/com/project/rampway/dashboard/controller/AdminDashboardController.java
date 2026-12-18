package com.project.rampway.dashboard.controller;

import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.access.service.SuperAdminOverview;
import com.project.rampway.dashboard.service.AdminDashboardService;
import com.project.rampway.dashboard.service.AdminDashboardService.Occupancy;
import com.project.rampway.dashboard.service.AdminDashboardService.OccupancyItem;
import com.project.rampway.siteadmin.service.SiteAdminDashboardService;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

/** 역할별 대시보드 요약 API를 제공합니다. */
@RestController
public class AdminDashboardController {
    private final AdminDashboardService dashboards;
    private final SiteAdminDashboardService site;
    private final SuperAdminOverview superAdmin;

    public AdminDashboardController(AdminDashboardService dashboards, SiteAdminDashboardService site, SuperAdminOverview superAdmin) {
        this.dashboards = dashboards;
        this.site = site;
        this.superAdmin = superAdmin;
    }

    /** 인증된 역할에 맞는 대시보드 집계와 목록 정보를 반환합니다. */
    @GetMapping("/api/admin/dashboard/summary")
    public ResponseEntity<?> summary(Authentication actor, @RequestParam(required = false) String date) {
        if (actor.getAuthorities().stream().anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()))) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(site.summary(parseDate(date)));
        }
        long actorId = Long.parseLong(actor.getName());
        if (actor.getAuthorities().stream().anyMatch(authority -> "ROLE_FIELD_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dashboards.fieldSummary(actorId, parseDate(date)));
        }
        if (actor.getAuthorities().stream().anyMatch(authority -> "ROLE_VESSEL_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(dashboards.vesselSummary(actorId, parseDate(date)));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(superAdmin.summary(actorId));
    }

    /** 선박 정원 카드에 사용한 조건과 같은 여객·차량 목록을 조회합니다. */
    @GetMapping("/api/admin/voyages/{id}/occupancy")
    public ResponseEntity<AdminPage<OccupancyItem>> vesselOccupancy(Authentication actor, @PathVariable @Positive long id,
            @RequestParam Occupancy category, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(dashboards.vesselOccupancy(Long.parseLong(actor.getName()), id, category, page, size));
    }

    private LocalDate parseDate(String date) {
        try {
            return date == null ? null : LocalDate.parse(date);
        } catch (DateTimeParseException ex) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_DATE", "날짜는 YYYY-MM-DD 형식으로 입력해 주세요.");
        }
    }
}
