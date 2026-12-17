package com.project.rampway.placement.admin.service;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.placement.admin.dto.UnplacedVehicleResponse;
import com.project.rampway.placement.repository.*;

import org.springframework.stereotype.Service;

import java.util.List;

// 배치안에 포함되지 않은 차량의 구간과 미배치 사유를 조회한다.
@Service
public class UnplacedVehicleService {
    private final UnplacedVehicleRepository vehicles;
    private final JpaJson json;

    public UnplacedVehicleService(UnplacedVehicleRepository vehicles, JpaJson json) {
        this.vehicles = vehicles;
        this.json = json;
    }

    // 저장된 미배치 차량·구간·사유를 관리자 응답으로 변환한다.
    public List<UnplacedVehicleResponse> findByPlanId(long id) {
        return vehicles.findByPlacementPlanId(id).stream()
                .sorted(java.util.Comparator.comparing(v -> v.getReservationVehicleId()))
                .map(
                        v ->
                                new UnplacedVehicleResponse(
                                        v.getPlacementPlanId(),
                                        v.getReservationVehicleId(),
                                        v.getVoyageId(),
                                        v.getReasonCode(),
                                        json.view(v.getDetails())))
                .toList();
    }
}
