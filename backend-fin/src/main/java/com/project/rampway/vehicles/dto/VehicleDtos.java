package com.project.rampway.vehicles.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import jakarta.validation.constraints.Pattern;

// vehicles 도메인의 공개 요청·응답 계약이다.
public final class VehicleDtos {
    private VehicleDtos() {}

    // 고객이 차량을 선택할 때 필요한 모델명, 규격과 운임 분류를 반환한다.
    public record Model(Long id, String manufacturer, String modelName, Integer modelYear,
                        String trimName, String vehicleType, Integer lengthMm, Integer widthMm,
                        Integer heightMm, BigDecimal curbWeightKg, BigDecimal maxWeightKg,
                        Integer seatCount, String fareClassCode, String visualModelKey) {}

    // 마이페이지 차량 응답에는 DB 소유자 식별자를 넣지 않는다.
    public record SavedVehicle(Long id, String plateNumber, Long vehicleModelId, String vehicleType,
                               Integer lengthMm, Integer widthMm, Integer heightMm, BigDecimal curbWeightKg,
                               String modelName, Boolean isPrimary) {}

    // 저장 차량의 입력은 번호판과 모델 식별자로 제한한다.
    public record Save(@NotBlank @Size(max = 30) String plateNumber, @NotNull @Positive Long vehicleModelId,
                       Boolean isPrimary) {}

    // 부분 수정은 제공한 필드만 적용한다.
    public record Patch(@Size(max = 30) @Pattern(regexp = ".*\\S.*") String plateNumber,
                        @Positive Long vehicleModelId, Boolean isPrimary) {}

    // 고객 조회는 차량 모델과 운임 분류만 노출하며 번호판 소유자 정보는 제외한다.
    public record Lookup(@NotBlank @Size(max = 30) String plateNumber) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record LookupResult(boolean matched, Long vehicleModelId, String modelName, String fareClassCode) {
        // 확인할 수 없는 번호판은 미매칭을 정상 응답으로 처리한다.
        public static LookupResult unmatched() {
            return new LookupResult(false, null, null, null);
        }
    }
    // 관리자 예약 조회는 차량 마스터와 모델의 실제 값을 반환한다. 운임·중량 누락은 조회 실패와 구분한다.
    public record AdminBookingVehicle(boolean matched, Long vehicleId, String plateNumber,
                                      Long vehicleModelId, String modelName, String vehicleType,
                                      Integer lengthMm, Integer widthMm, Integer heightMm,
                                      BigDecimal curbWeightKg, BigDecimal maxWeightKg, String fareClassCode) {
        public static AdminBookingVehicle unmatched() {
            return new AdminBookingVehicle(false, null, null, null, null, null, null, null, null, null, null, null);
        }
    }
}
