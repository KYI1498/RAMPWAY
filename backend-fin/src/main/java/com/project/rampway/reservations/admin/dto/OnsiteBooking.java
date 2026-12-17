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

    public record Booking(
            @NotNull @Positive Long voyageId,
            @NotNull @Positive Long boardingStopId,
            @NotNull @Positive Long disembarkingStopId,
            @NotBlank @Size(max = 50) String bookerName,
            @NotBlank @Size(max = 20) String bookerPhone,
            @NotBlank @Email @Size(max = 255) String bookerEmail,
            @NotEmpty @Size(max = 100) List<@NotNull @Valid PassengerInput> passengers,
            @NotNull @Size(max = 100) List<@NotNull @Valid VehicleInput> vehicles,
            @PositiveOrZero Long expectedTotalAmount) {}

    public record PassengerInput(
            String name, LocalDate birthDate, String passengerType, Long fareId) {}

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
