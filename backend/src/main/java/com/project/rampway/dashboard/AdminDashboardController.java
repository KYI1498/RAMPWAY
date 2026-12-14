package com.project.rampway.dashboard;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;

/** 최고·현장·선박관리자용 대시보드 요약 API를 제공합니다. */
@RestController
public class AdminDashboardController {
    private final AdminDashboardService dashboards;

    public AdminDashboardController(AdminDashboardService dashboards) {
        this.dashboards = dashboards;
    }

    @GetMapping("/api/admin/dashboard/summary")
    public ResponseEntity<AdminDashboardService.DashboardSummary> summary(Principal principal) {
        return ResponseEntity.ok(dashboards.summary(Long.parseLong(principal.getName())));
    }
}
