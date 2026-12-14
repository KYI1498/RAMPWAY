package com.project.rampway.reservation.dto;

import com.project.rampway.payment.dto.GuestPaymentDtos.PaymentView;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/** 비회원 예약 견적·생성·조회에 사용하는 요청과 응답을 정의합니다. */
public final class GuestBookingDtos {
    private GuestBookingDtos() {}

    public record Booking(Long voyageId, Long boardingStopId, Long disembarkingStopId, String bookerName, String bookerPhone,
                   String bookerEmail, List<PassengerInput> passengers, List<VehicleInput> vehicles,
                   Long expectedTotalAmount) {}

    public record PassengerInput(String name, LocalDate birthDate, String passengerType, Long fareId) {}

    public record VehicleInput(String plateNumber, Long vehicleModelId, Long registeredVehicleId, Integer driverPassengerIndex,
                        Long fareId, BigDecimal declaredWeightKg) {}

    public record Quote(long voyageId, long boardingStopId, long disembarkingStopId, long totalAmount, List<Line> lineItems) {}

    public record Line(String category, long fareId, long amount) {}

    public record Detail(long reservationId, String reservationNumber, long voyageId, long boardingStopId,
                  long disembarkingStopId, long totalAmount, String status, OffsetDateTime paymentExpiresAt,
                  List<Passenger> passengers, List<Vehicle> vehicles, List<PaymentView> payments) {}

    public record Created(Detail reservation, String guestToken, String purpose, int expiresIn) {}

    public record Passenger(long passengerId, String name, String ticketNumber, long fareId, long appliedAmount) {}

    public record Vehicle(long reservationVehicleId, Long registeredVehicleId, long driverPassengerId, String plateNumber,
                   long fareId, long appliedAmount, BigDecimal declaredWeightKg, BigDecimal measuredWeightKg, String status) {}
}
