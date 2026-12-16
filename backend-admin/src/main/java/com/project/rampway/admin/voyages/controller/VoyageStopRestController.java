package com.project.rampway.admin.voyages.controller;

import com.project.rampway.admin.voyages.service.VoyageStopService;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.JsonNode;

import java.util.List;

// 운항 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
@RequestMapping("/api/voyages/{id}")
public class VoyageStopRestController {
    private final VoyageStopService stops;

    public VoyageStopRestController(VoyageStopService stops) {
        this.stops = stops;
    }

    // 운항 기항지를 stop_order 순서로 조회한다.
    @GetMapping("/stops")
    public ResponseEntity<List<JsonNode>> stops(@PathVariable long id) {
        return ResponseEntity.ok(stops.stops(id));
    }

    // 운항 인접 구간을 segment_order 순서로 조회한다.
    @GetMapping("/segments")
    public ResponseEntity<List<JsonNode>> segments(@PathVariable long id) {
        return ResponseEntity.ok(stops.segments(id));
    }

    // SCHEDULED 운항의 기항지·시각을 검사한 뒤 기항지와 인접 구간을 같은 트랜잭션에서 다시 구성한다.
    @PutMapping("/stops")
    public ResponseEntity<List<JsonNode>> configure(
            @PathVariable long id, @RequestBody JsonNode input) {
        return ResponseEntity.ok(stops.configure(id, input));
    }
}
