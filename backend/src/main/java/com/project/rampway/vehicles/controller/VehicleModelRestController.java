package com.project.rampway.vehicles.controller;

import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.service.VehicleModelService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// 고객이 차량을 등록할 때 사용할 모델 목록과 상세 정보를 제공함
@RestController
@RequestMapping("/api/vehicle-models")
public class VehicleModelRestController {

    private final VehicleModelService vehicleModelService;

    // Spring이 차량 모델 서비스를 생성자로 주입
    public VehicleModelRestController(VehicleModelService vehicleModelService) {
        this.vehicleModelService = vehicleModelService;
    }

    // 차량 모델 목록을 페이지당 10건씩 조회함
    @GetMapping
    public PageResponse<VehicleDtos.Model> getVehicleModels(
            @RequestParam(name = "page", required = false) Integer page
    ) {
        return vehicleModelService.getVehicleModels(page);
    }

    // URL의 모델 ID로 차량 모델 한건을 조회함
    @GetMapping("/{id}")
    public VehicleDtos.Model getVehicleModel(@PathVariable("id") Long id) {
        return vehicleModelService.getVehicleModel(id);
    }
}
