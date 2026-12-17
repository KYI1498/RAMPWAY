package com.project.rampway.vehicles.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.service.VehicleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

// 로그인한 회원의 등록 차량을 관리하는 api임
@RestController
@RequestMapping("/api/members/me/vehicles")
public class VehicleRestController {

    private final VehicleService vehicleService;

    // Spring이 차량 서비스를 생성자로 주입함
    public VehicleRestController(VehicleService vehicleService) {
        this.vehicleService = vehicleService;
    }

    // 본인 차량 목록을 한 페이지에 10건씩 조회함
    @GetMapping
    public PageResponse<VehicleDtos.SavedVehicle> getMyVehicles(
            @AuthenticationPrincipal SessionPrincipal principal,
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return vehicleService.getMyVehicles(principal.memberId(), page);
    }

    // 차량 등록 요청을 검증하고 새 차량과 함께 201을 반환
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public VehicleDtos.SavedVehicle registerMyVehicle(
            @AuthenticationPrincipal SessionPrincipal principal,
            @Valid @RequestBody VehicleDtos.Save request
    ) {
        return vehicleService.registerMyVehicle(principal.memberId(), request);
    }

    // URL의 등록 차량 ID를 받아 본인 차량에 요청된 변경을 적용
    @PatchMapping("/{id}")
    public VehicleDtos.SavedVehicle updateMyVehicle(
            @AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable("id") Long id,
            @Valid @RequestBody VehicleDtos.Patch request
    ) {
        return vehicleService.updateMyVehicle(principal.memberId(), id, request);
    }

    // 본인 차량을 삭제 처리하고 성공하면 본문 없이 204를 반환
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteMyVehicle(
            @AuthenticationPrincipal SessionPrincipal principal,
            @PathVariable("id") Long id
    ) {
        vehicleService.deleteMyVehicle(principal.memberId(), id);
    }
}