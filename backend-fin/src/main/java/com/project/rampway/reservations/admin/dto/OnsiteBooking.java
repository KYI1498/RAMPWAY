package com.project.rampway.reservations.admin.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

// 현장 예약·차량 운영 요청에 필요한 입력 또는 화면에 전달할 응답 값을 정의한다.
public final class OnsiteBooking {
    private OnsiteBooking() {}

    // 현장·관리자 공통 접수 DTO다. 고정 차량 대수 상한 없이 선박 잔여 용량과 차량별 운전자로 제한한다.
    // 온라인 마감 이후라도 승선 마감 전에는 관리자 접수 정책에 따라 별도 검사를 거친다.
    // expectedTotalAmount는 availability 응답 금액이며, 생성 시 금액이 바뀌면 재조회해야 한다.
    // 생성 시 expectedTotalAmount는 필수다. availability 조회에서는 생략할 수 있어 필드 자체는 nullable이다.
    // 온라인의 alightingStopId와 달리 관리자 접수는 disembarkingStopId를 사용한다.
    public record Booking(
            @NotNull @Positive Long voyageId,
            @NotNull @Positive Long boardingStopId,
            @NotNull @Positive Long disembarkingStopId,
            @NotBlank @Size(max = 50) String bookerName,
            @NotBlank @Size(max = 20) String bookerPhone,
            @NotBlank @Email @Size(max = 255) String bookerEmail,
            @NotEmpty @Size(max = 100) List<@NotNull @Valid PassengerInput> passengers,
            @NotNull List<@NotNull @Valid VehicleInput> vehicles,
            @PositiveOrZero Long expectedTotalAmount) {}

    public record PassengerInput(
            String name, LocalDate birthDate, String passengerType, Long fareId) {}

    /**
     * driverPassengerIndex는 passengers 배열의 0 기반 인덱스이며 차량마다 서로 다른 운전자가 필요하다.
     * 현재 현장 접수는 비회원 전용이므로 registeredVehicleId를 통한 회원 차량 연결은 지원하지 않는다.
     * declaredWeightKg는 검증·요청 이력용이다. 실제 예약 용량 확보에는 모델의 maxWeightKg를 사용한다.
     * fareId는 선택한 구간·차종에 맞는 활성 운임인지 서버가 확인한다.
     */
    public record VehicleInput(
            String plateNumber,
            Long vehicleModelId,
            Long registeredVehicleId,
            Integer driverPassengerIndex,
            Long fareId,
            BigDecimal declaredWeightKg) {}

    public record Quote(
            long voyageId,
            long boardingStopId,
            long disembarkingStopId,
            long totalAmount,
            List<Line> lineItems) {}

    public record Line(String category, long fareId, long amount) {}

    public record Reservation(
            long reservationId, String reservationNumber, long amount, String status) {}
}
