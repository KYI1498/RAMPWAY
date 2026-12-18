package com.project.rampway.catalog.controller;

import com.project.rampway.catalog.service.VoyageControlService;
import com.project.rampway.catalog.service.VoyageControlService.Deadlines;
import com.project.rampway.catalog.service.VoyageControlService.DeadlineUpdate;
import com.project.rampway.catalog.service.VoyageControlService.SegmentUpdate;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.security.Principal;
import java.util.List;

/** 최고관리자의 예약 마감 시간과 운항 구간 판매 상태를 변경합니다. */
@RestController
public class VoyageControlController {
    private final VoyageControlService operations;

    public VoyageControlController(VoyageControlService operations) {
        this.operations = operations;
    }

    /** 출항 전에 예약·승선 마감을 변경하고 전후 값을 남깁니다. */
    @PatchMapping("/api/voyage-stops/{id}/deadlines")
    public ResponseEntity<Deadlines> changeDeadlines(@PathVariable @Positive long id,
            @Valid @RequestBody DeadlineUpdate request, Principal actor) {
        return ResponseEntity.ok(operations.changeDeadlines(Long.parseLong(actor.getName()), id, request));
    }

    /** 운항편의 전체 구간에 대해 판매 상태를 변경합니다. */
    @PutMapping("/api/voyages/{id}/segments")
    public ResponseEntity<List<JsonNode>> replaceSegmentStatuses(@PathVariable @Positive long id,
            @Valid @RequestBody SegmentConfiguration request, Principal actor) {
        return ResponseEntity.ok(operations.replaceSegmentStatuses(Long.parseLong(actor.getName()), id, request.segments()));
    }

    public record SegmentConfiguration(@NotNull @Size(min = 1, max = 99) List<@NotNull @Valid SegmentUpdate> segments) {}
}
