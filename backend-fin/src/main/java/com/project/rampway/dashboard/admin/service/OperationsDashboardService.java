package com.project.rampway.dashboard.admin.service;

import com.project.rampway.common.dto.AdminPage;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

// 같은 읽기 스냅샷에서 운항별 운영 대시보드를 조회한다.
@Service
public class OperationsDashboardService {
    private final OperationsDashboardQueryService dashboard;

    public OperationsDashboardService(OperationsDashboardQueryService dashboard) {
        this.dashboard = dashboard;
    }

    // 같은 읽기 스냅샷에서 담당 운항의 운영 대시보드를 조회한다.
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public AdminPage<JsonNode> list(long actor, LocalDate date, int page, int size) {
        return dashboard.list(actor, date, page, size);
    }
}
