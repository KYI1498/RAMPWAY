package com.project.rampway.vessels.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.vessels.dto.VesselDtos;
import com.project.rampway.vessels.service.VesselService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객 화면에 공개할 선박 목록과 상세 조회 요청을 처리
@RestController
@RequestMapping("/api/vessels")
public class VesselRestController {

    private final VesselService vesselService;

    // Spring이 선박 서비스를 생성자로 주입함
    public VesselRestController(VesselService vesselService) {
        this.vesselService = vesselService;
    }

    // 활성 선박 목록을 페이지당 10건씩 조회 (페이징처리)
    @GetMapping
    public PageResponse<VesselDtos.Summary> getVessels(
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return vesselService.getVessels(page);
    }

    // URL에서 선박 ID를 받아 공개 가능한 선박 한건을 조회
    @GetMapping("/{id}")
    public VesselDtos.Summary getVessel(@PathVariable("id") Long id) {
        return vesselService.getVessel(id);
    }
}
