package com.project.rampway.ports.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.ports.dto.PortDtos;
import com.project.rampway.ports.service.PortService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객 화면에서 사용하는 공개 항구 조회 API
@RestController
@RequestMapping("/api/ports")
public class PortRestController {

    private final PortService portService;

    // spring이 항구 서비스를 생성자 주입함
    public PortRestController(PortService portService) {
        this.portService = portService;
    }

    // 활성 항구 목록을 페이지당 10건씩 조회
    @GetMapping
    public PageResponse<PortDtos.Summary> getPorts(
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return portService.getPorts(page);
    }

    // URL에서 항구 ID를 받아 공개 가능한 항구 한 건을 조회
    @GetMapping("/{id}")
    public PortDtos.Summary getPort(@PathVariable("id") Long id) {
        return portService.getPort(id);
    }
}
