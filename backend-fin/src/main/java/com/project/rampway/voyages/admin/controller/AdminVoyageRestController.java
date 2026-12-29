package com.project.rampway.voyages.admin.controller;

import static com.project.rampway.common.web.HttpResponses.noStore;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.members.admin.service.SuperAdminOverview;
import com.project.rampway.voyages.admin.service.VoyageControlService;
import com.project.rampway.voyages.admin.service.VoyageControlService.DeadlineUpdate;
import com.project.rampway.voyages.admin.service.VoyageControlService.Deadlines;
import com.project.rampway.voyages.admin.service.VoyageControlService.SegmentUpdate;
import com.project.rampway.voyages.admin.service.VoyageStopService;

import jakarta.validation.Valid;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import com.project.rampway.voyages.admin.dto.VoyageDto;
import com.project.rampway.voyages.admin.service.AdminVoyageService;

import jakarta.validation.constraints.*;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

// 운항 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@com.project.rampway.common.web.AdminEndpoint
@RestController
@RequestMapping("/api/admin")
public class AdminVoyageRestController {
    private final AdminVoyageService service;

    private final SuperAdminOverview overview;
    private final VoyageStopService stops;
    private final VoyageControlService operations;

    public AdminVoyageRestController(AdminVoyageService service, SuperAdminOverview overview,
            VoyageStopService stops, VoyageControlService operations) {
        this.service = service;
        this.overview = overview;
        this.stops = stops;
        this.operations = operations;
    }

    // 상태별 운영 목록과 구분해 운항 기준정보를 페이지 단위로 조회한다.
    @GetMapping(path = "/voyages", params = "view=CATALOG")
    public ResponseEntity<AdminPage<JsonNode>> list(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok(service.list(page, size));
    }

    // 운항 기준정보 상세를 조회한다.
    @GetMapping("/voyages/{id}")
    public ResponseEntity<JsonNode> detail(@PathVariable @Positive long id) {
        return ResponseEntity.ok(service.detail(id));
    }

    // 운항 등록 입력을 검증해 기준정보를 저장한다.
    @PostMapping("/voyages")
    public ResponseEntity<JsonNode> create(
            @RequestBody VoyageDto.Write input) {
        return ResponseEntity.status(201).body(service.create(input));
    }

    // 운항 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @PatchMapping("/voyages/{id}")
    public ResponseEntity<JsonNode> update(
            @PathVariable @Positive long id, @RequestBody JsonNode input) {
        return ResponseEntity.ok(service.write(id, input));
    }

    // 최고 관리자가 상태별 전체 운항 목록을 페이지 조회한다.
    @GetMapping("/voyages")
    public ResponseEntity<AdminPage<Map<String, Object>>> voyages(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "") @Size(max = 100) String keyword,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dateFrom,
            @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate dateTo,
            @RequestParam(required = false) @Positive Long vesselId,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return noStore(overview.voyages(status, keyword, dateFrom, dateTo, vesselId, page, size));
    }

    // 운항 기항지를 stop_order 순서로 조회한다.
    @GetMapping("/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> stops(@PathVariable long id) {
        return ResponseEntity.ok(stops.stops(id));
    }

    // 운항 인접 구간을 segment_order 순서로 조회한다.
    @GetMapping("/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> segments(@PathVariable long id) {
        return ResponseEntity.ok(stops.segments(id));
    }

    // SCHEDULED 운항의 기항지·시각을 검사한 뒤 기항지와 인접 구간을 같은 트랜잭션에서 다시 구성한다.
    @PutMapping("/voyages/{id}/stops")
    public ResponseEntity<List<JsonNode>> configure(
            @PathVariable long id, @RequestBody JsonNode input) {
        return ResponseEntity.ok(stops.configure(id, input));
    }

    // 기항지 마감 시각을 변경하고 기존 deadline_overrides에 전후 이력을 남긴다.
    @PatchMapping("/voyage-stops/{id}/deadlines")
    public ResponseEntity<Deadlines> changeDeadlines(
            @PathVariable @Positive long id,
            @Valid @RequestBody DeadlineUpdate request,
            Principal actor) {
        return ResponseEntity.ok(
                operations.changeDeadlines(Long.parseLong(actor.getName()), id, request));
    }

    // 구간 소속과 변경 가능 상태를 확인하고 OPEN·CLOSED·CANCELLED 상태를 일괄 반영한다.
    @PutMapping("/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> replaceSegmentStatuses(
            @PathVariable @Positive long id,
            @Valid @RequestBody SegmentConfiguration request,
            Principal actor) {
        return ResponseEntity.ok(
                operations.replaceSegmentStatuses(
                        Long.parseLong(actor.getName()), id, request.segments()));
    }

    public record SegmentConfiguration(
            @NotNull @Size(min = 1, max = 99) List<@NotNull @Valid SegmentUpdate> segments) {}
}
