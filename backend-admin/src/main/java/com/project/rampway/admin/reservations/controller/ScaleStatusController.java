package com.project.rampway.admin.reservations.controller;

import static com.project.rampway.admin.common.web.HttpResponses.noStore;

import com.project.rampway.admin.reservations.dto.ScaleStatus;
import com.project.rampway.admin.reservations.service.ScaleStatusService;

import jakarta.validation.constraints.Positive;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.List;

// 현장 예약·차량 운영 요청을 받아 입력을 검사하고 서비스 처리 결과를 HTTP 응답으로 반환한다.
@RestController
public class ScaleStatusController {
    private final ScaleStatusService scales;

    public ScaleStatusController(ScaleStatusService scales) {
        this.scales = scales;
    }

    // 기항지 접근 권한을 검사하고 담당 계근기 현황을 조회한다.
    @GetMapping("/api/voyage-stops/{id}/scales")
    public ResponseEntity<List<ScaleStatus>> list(
            @PathVariable @Positive long id, Principal actor) {
        return noStore(scales.list(Long.parseLong(actor.getName()), id));
    }
}
