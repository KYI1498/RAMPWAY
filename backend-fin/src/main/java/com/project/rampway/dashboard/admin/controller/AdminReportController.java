package com.project.rampway.dashboard.admin.controller;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.web.AdminEndpoint;
import com.project.rampway.dashboard.admin.service.AdminReportService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import java.security.Principal;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

// 최고관리자가 CSV 화면에서 사용할 보고서를 페이지 단위로 조회한다.
@AdminEndpoint
@RestController
@RequestMapping("/api/admin/reports")
public class AdminReportController {
    private final AdminReportService reports;

    public AdminReportController(AdminReportService reports) {
        this.reports = reports;
    }

    // 날짜는 한국 시간의 양 끝 날짜를 포함한다.
    @GetMapping("/{report:sales|admin-activity|island-operations|placement-history}")
    public ResponseEntity<AdminPage<JsonNode>> report(
            Principal actor, @PathVariable String report,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) @Positive Long portId,
            @RequestParam(required = false) @Positive Long vesselId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        var kind = switch (report) {
            case "sales" -> AdminReportService.Kind.SALES;
            case "admin-activity" -> AdminReportService.Kind.ADMIN_ACTIVITY;
            case "island-operations" -> AdminReportService.Kind.ISLAND_OPERATIONS;
            default -> AdminReportService.Kind.PLACEMENT_HISTORY;
        };
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reports.report(Long.parseLong(actor.getName()), kind, from, to, portId, vesselId, page, size));
    }
}
