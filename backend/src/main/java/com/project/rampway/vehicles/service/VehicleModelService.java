package com.project.rampway.vehicles.service;

import com.project.rampway.common.dto.ListPaging;
import com.project.rampway.common.dto.PageResponse;
import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.vehicles.dto.VehicleDtos;
import com.project.rampway.vehicles.entity.VehicleModel;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 고객이 차량 등록 화면에서 선택할 차량 모델을 조회함
@Service
@Transactional(readOnly = true)
public class VehicleModelService {

    private final VehicleModelRepository vehicleModelRepository;

    // Spring이 차량 모델 저장소를 생성자로 주입하
    public VehicleModelService(VehicleModelRepository vehicleModelRepository) {
        this.vehicleModelRepository = vehicleModelRepository;
    }

    // 차량 모델 엔티티를 고객 화면용 응답 레코드로 반환함
    private VehicleDtos.Model toModel(VehicleModel model) {
        return new VehicleDtos.Model(
                model.getId(),
                model.getManufacturer(),
                model.getModelName(),
                model.getModelYear(),
                model.getTrimName(),
                model.getVehicleType(),
                model.getLengthMm(),
                model.getWidthMm(),
                model.getHeightMm(),
                model.getCurbWeightKg(),
                model.getMaxWeightKg(),
                model.getSeatCount(),
                model.getFareClassCode()
        );
    }

    // 차량 모델을 제조사, 모델명, ID 순으로 정렬해 10건씩 조회함
    public PageResponse<VehicleDtos.Model> getVehicleModels(Integer page) {
        var models = vehicleModelRepository
                .findAllByOrderByManufacturerAscModelNameAscIdAsc(ListPaging.request(page))
                .map(this::toModel);

        return PageResponse.from(models);
    }

    // 모델 한건을 조회하고 등록된 모델이 없으면 공통 404 오류 반환함
    public VehicleDtos.Model getVehicleModel(Long modelId) {
        VehicleModel model = vehicleModelRepository.findById(modelId)
                .orElseThrow(() -> new ApiException(ErrorCode.HTTP_404));

        return toModel(model);
    }
}
