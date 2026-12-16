package com.project.rampway.reservations.dto;

import com.project.rampway.reservations.dto.ReservationDtos.PassengerInput;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

// 같은 편도 예약의 여객 추가와 차액 결제를 연결한다.
public final class ReservationChangeDtos {
    private ReservationChangeDtos() {}

    public record Change(@NotNull @Size(min = 1, max = 100)
                         List<@NotNull @Valid PassengerInput> additionalPassengers) {}
    public record Pay(@NotNull UUID changeId) {}
    public record Result(UUID changeId, Long reservationId, String status, long previousAmount,
                         long newAmount, long additionalAmount, Instant expiresAt) {}
}
