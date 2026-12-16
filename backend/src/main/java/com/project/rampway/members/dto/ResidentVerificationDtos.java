package com.project.rampway.members.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

// 신청 진행 상태와 현재 예약에 사용할 수 있는 승인 자격을 따로 반환한다.
public final class ResidentVerificationDtos {
    private ResidentVerificationDtos() {}

    // 신청자는 거주지 항구만 선택한다. 증빙과 심사 결과는 별도 경로에서 관리한다.
    public record Apply(@NotNull @Positive Long portId) {}

    public record Application(UUID applicationId, Long portId, String status, Instant submittedAt,
                              Instant reviewedAt, String rejectionReason, Instant evidenceSubmittedAt) {}

    public record Eligibility(Long portId, LocalDate validUntil, Instant verifiedAt, String status) {}

    public record Status(Application application, Eligibility eligibility) {}
}
