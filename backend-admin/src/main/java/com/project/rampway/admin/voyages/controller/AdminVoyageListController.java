package com.project.rampway.admin.voyages.controller;

import static com.project.rampway.admin.common.web.HttpResponses.noStore;

import com.project.rampway.admin.common.dto.AdminPage;
import com.project.rampway.admin.members.service.SuperAdminOverview;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

// 운항 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
@RequestMapping("/api/admin")
public class AdminVoyageListController {
    private final SuperAdminOverview overview;

    public AdminVoyageListController(SuperAdminOverview overview) {
        this.overview = overview;
    }

    // 최고 관리자가 상태별 전체 운항 목록을 페이지 조회한다.
    @GetMapping("/voyages")
    public ResponseEntity<AdminPage<Map<String, Object>>> voyages(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return noStore(overview.voyages(status, page, size));
    }
}
