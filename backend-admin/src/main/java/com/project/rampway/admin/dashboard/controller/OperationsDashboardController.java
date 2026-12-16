package com.project.rampway.admin.dashboard.controller;

import static com.project.rampway.admin.common.web.HttpResponses.noStore;

import com.project.rampway.admin.common.dto.AdminPage;
import com.project.rampway.admin.dashboard.service.OperationsDashboardService;

import jakarta.validation.constraints.*;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

import java.security.Principal;
import java.time.LocalDate;

// 관리자 대시보드 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
@RequestMapping("/api/admin/dashboard/voyages")
public class OperationsDashboardController {
    private final OperationsDashboardService dashboard;

    public OperationsDashboardController(OperationsDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    // 같은 읽기 스냅샷에서 담당 운항의 운영 대시보드를 조회한다.
    @GetMapping
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                    LocalDate date,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            Principal actor) {
        return noStore(dashboard.list(Long.parseLong(actor.getName()), date, page, size));
    }
}
