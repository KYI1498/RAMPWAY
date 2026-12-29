package com.project.rampway.dashboard.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.dashboard.admin.service.OperationsDashboardService;
import java.security.Principal;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.RequestMapping;
import tools.jackson.databind.JsonNode;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.dashboard.admin.service.AdminDashboardService;
import com.project.rampway.dashboard.admin.service.AdminDashboardService.Occupancy;
import com.project.rampway.dashboard.admin.service.AdminDashboardService.OccupancyItem;
import com.project.rampway.members.admin.service.SuperAdminOverview;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.service.VoyageService;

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
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin")
public class AdminDashboardController {
    private final AdminDashboardService dashboards;
    private final SuperAdminOverview superAdmin;
    private final OperationsDashboardService operations;
    private final VoyageService voyages;
    private final com.project.rampway.dashboard.admin.service.VesselScheduleService vesselSchedule;

    public AdminDashboardController(
            AdminDashboardService dashboards, SuperAdminOverview superAdmin, OperationsDashboardService operations,
            VoyageService voyages, com.project.rampway.dashboard.admin.service.VesselScheduleService vesselSchedule) {
        this.dashboards = dashboards;
        this.superAdmin = superAdmin;
        this.operations = operations;
        this.voyages = voyages;
        this.vesselSchedule = vesselSchedule;
    }

    @GetMapping("/dashboard/vessel-schedule")
    public ResponseEntity<?> vesselSchedule(Principal actor,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
            @RequestParam(required = false) @Positive Long portId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(vesselSchedule.schedule(Long.parseLong(actor.getName()), date, portId, page, size));
    }

    @GetMapping("/dashboard/assigned-voyages/{id}")
    public ResponseEntity<VoyageDtos.Detail> assignedVoyage(Principal actor, @PathVariable @Positive long id) {
        return noStore(voyages.getAssignedVoyage(Long.parseLong(actor.getName()), id));
    }

    // 최고 관리자는 시스템 집계를, 현장·선박 관리자는 활성 담당 범위 집계를 조회한다.
    @GetMapping("/dashboard/summary")
    public ResponseEntity<?> summary(
            Authentication actor, @RequestParam(required = false) String date,
            @RequestParam(defaultValue = "OPERATIONAL") String mode,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        long actorId = Long.parseLong(actor.getName());
        if (actor.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_FIELD_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(dashboards.fieldSummary(actorId, parseDate(date), page, size));
        }
        if (actor.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_VESSEL_MANAGER".equals(authority.getAuthority()))) {
            return ResponseEntity.ok()
                    .cacheControl(CacheControl.noStore())
                    .body(dashboards.vesselSummary(actorId, parseDate(date), page, size, mode));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(superAdmin.summary(actorId));
    }

    // 담당 운항의 승선·대기 승객 또는 선적·대기 차량 목록을 구분해 조회한다.
    @GetMapping("/voyages/{id}/occupancy")
    public ResponseEntity<AdminPage<OccupancyItem>> vesselOccupancy(
            Authentication actor,
            @PathVariable @Positive long id,
            @RequestParam Occupancy category,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(
                        dashboards.vesselOccupancy(
                                Long.parseLong(actor.getName()), id, category, page, size));
    }

    // 같은 읽기 스냅샷에서 담당 운항의 운영 대시보드를 조회한다.
    @GetMapping("/dashboard/voyages")
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate date,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            Principal actor) {
        return noStore(operations.list(Long.parseLong(actor.getName()), date, page, size));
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
