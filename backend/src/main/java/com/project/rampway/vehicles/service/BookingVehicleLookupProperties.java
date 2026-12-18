package com.project.rampway.vehicles.service;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

// 고객 조회용으로 별도 승인된 번호판과 차량 모델 ID만 배포 환경에서 설정한다.
@ConfigurationProperties("rampway.booking.vehicle-lookup")
public record BookingVehicleLookupProperties(List<ApprovedVehicle> approvedVehicles) {
    public BookingVehicleLookupProperties {
        approvedVehicles = approvedVehicles == null ? List.of() : List.copyOf(approvedVehicles);
    }

    // 요금 분류는 등록값이 아닌 차량 모델 테이블의 승인 분류에서 읽는다.
    public record ApprovedVehicle(String plateNumber, Long vehicleModelId) {}
}
