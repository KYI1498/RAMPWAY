package com.project.rampway.fares.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.fares.dto.FareDtos;
import com.project.rampway.fares.service.FareService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객이 공개 운임표의 목록과 상세를 조회하는 API
@RestController
@RequestMapping("/api/fares")
public class FareRestController {

    private final FareService fareService;

    // 운임 서비스 생성자 주입
    public FareRestController(FareService fareService) {
        this.fareService = fareService;
    }

    // 활성 운임 목록을 한 페이지에 10건씩 조회 (페이징 처리)
    @GetMapping
    public PageResponse<FareDtos.Fare> getFares(
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return fareService.getFares(page);
    }

    @GetMapping(params = "vesselId")
    public PageResponse<FareDtos.VesselFare> getVesselFares(
            @RequestParam("vesselId") Long vesselId,
            @RequestParam(name = "departurePortId", required = false) Long departurePortId,
            @RequestParam(name = "arrivalPortId", required = false) Long arrivalPortId,
            @RequestParam(name = "fareType", required = false) String fareType,
            @RequestParam(name = "date", required = false) java.time.LocalDate date,
            @RequestParam(name = "page", required = false) Integer page) {
        return fareService.getVesselFares(vesselId, departurePortId, arrivalPortId, fareType, date, page);
    }

    // URL에서 운임 ID를 받아 공개 가능한 운임 한 건을 조회
    @GetMapping("/{id}")
    public FareDtos.Fare getFare(@PathVariable("id") Long id) {
        return fareService.getFare(id);
    }
}
