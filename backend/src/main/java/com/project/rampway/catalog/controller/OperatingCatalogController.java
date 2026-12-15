package com.project.rampway.catalog.controller;

import com.project.rampway.access.dto.AdminPage;
import com.project.rampway.catalog.service.AdminCatalogService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/** 최고 관리자가 정기 시간표와 선박별 운임 기준을 관리하는 API입니다. */
@RestController
@RequestMapping("/api/admin")
public class OperatingCatalogController {
    private final AdminCatalogService catalog;

    public OperatingCatalogController(AdminCatalogService catalog) {
        this.catalog = catalog;
    }

    /** 선박과 적용일로 정기 시간표 또는 선박별 운임을 조회합니다. */
    @GetMapping("/{kind:sailing-schedules|vessel-fares}")
    public ResponseEntity<AdminPage<JsonNode>> operatingCatalog(@PathVariable String kind,
            @RequestParam(required = false) @Positive Long vesselId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate effectiveOn,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(catalog.listOperatingCatalog(kind, vesselId, effectiveOn, page, size));
    }

    /** 편집 대상의 현재 값을 조회합니다. */
    @GetMapping("/{kind:sailing-schedules|vessel-fares}/{id}")
    public ResponseEntity<JsonNode> operatingCatalogItem(@PathVariable String kind, @PathVariable @Positive long id) {
        return ResponseEntity.ok(catalog.detail(kind, null, id));
    }

    /** 운영 기준정보를 등록하고 저장된 항목을 반환합니다. */
    @PostMapping("/{kind:sailing-schedules|vessel-fares}")
    public ResponseEntity<JsonNode> createOperatingCatalog(@PathVariable String kind, @RequestBody JsonNode body) {
        return ResponseEntity.status(201).body(catalog.writeOperatingCatalog(kind, null, body));
    }

    /** 요청에 포함된 필드만 변경합니다. */
    @PatchMapping("/{kind:sailing-schedules|vessel-fares}/{id}")
    public ResponseEntity<JsonNode> updateOperatingCatalog(@PathVariable String kind, @PathVariable @Positive long id,
            @RequestBody JsonNode body) {
        return ResponseEntity.ok(catalog.writeOperatingCatalog(kind, id, body));
    }
}
