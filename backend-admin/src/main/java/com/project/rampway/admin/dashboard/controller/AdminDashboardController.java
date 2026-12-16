package com.project.rampway.admin.dashboard.controller;

import com.project.rampway.admin.common.dto.AdminPage;
import com.project.rampway.admin.common.exception.AdminRequestException;
import com.project.rampway.admin.dashboard.service.AdminDashboardService;
import com.project.rampway.admin.dashboard.service.AdminDashboardService.Occupancy;
import com.project.rampway.admin.dashboard.service.AdminDashboardService.OccupancyItem;
import com.project.rampway.admin.members.service.SuperAdminOverview;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;

// 관리자 대시보드 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
public class AdminDashboardController {
    private final AdminDashboardService dashboards;
    private final SuperAdminOverview superAdmin;

    public AdminDashboardController(
            AdminDashboardService dashboards, SuperAdminOverview superAdmin) {
        this.dashboards = dashboards;
        this.superAdmin = superAdmin;
    }

    // 최고 관리자는 시스템 집계를, 현장·선박 관리자는 활성 담당 범위 집계를 조회한다.
    @GetMapping("/api/admin/dashboard/summary")
    public ResponseEntity<?> summary(
            Authentication actor, @RequestParam(required = false) String date) {
        long actorId = Long.parseLong(actor.getName());
        if (actor.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_FIELD_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(dashboards.fieldSummary(actorId, parseDate(date)));
        }
        if (actor.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_VESSEL_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(dashboards.vesselSummary(actorId, parseDate(date)));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(superAdmin.summary(actorId));
    }

    // 담당 운항의 승선·대기 승객 또는 선적·대기 차량 목록을 구분해 조회한다.
    @GetMapping("/api/admin/voyages/{id}/occupancy")
    public ResponseEntity<AdminPage<OccupancyItem>> vesselOccupancy(
            Authentication actor,
            @PathVariable @Positive long id,
            @RequestParam Occupancy category,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        dashboards.vesselOccupancy(
                                Long.parseLong(actor.getName()), id, category, page, size));
    }

    private LocalDate parseDate(String date) {
        try {
            return date == null ? null : LocalDate.parse(date);
        } catch (DateTimeParseException ex) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "INVALID_DATE", "날짜는 YYYY-MM-DD 형식으로 입력해 주세요.");
        }
    }
}
