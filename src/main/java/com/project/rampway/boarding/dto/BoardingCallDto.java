package com.project.rampway.boarding.dto;

import java.time.Instant;
import java.util.UUID;

// 승하선 화면의 요청·응답은 한 파일에서 관리하고 기존 API 필드명을 유지한다.
public final class BoardingCallDto {
    private BoardingCallDto() {}
    // Call은 전광판 응답, Stop은 담당 기항지, Resume은 스케줄러 재개 대상이다.
    public record Call(long id, long vehicleId, int loadingOrder, String plateNumber,
                       String status, Instant calledAt, Instant nextAt, Instant updatedAt) {}
    public record Stop(long stopId, long voyageId, String vesselName) {}
    public record Resume(long stop, long actor) {}
    // calledAt과 phase는 안내 회차를 식별하고 ownerId는 음성을 재생하는 화면을 식별한다.
    public record Playback(@jakarta.validation.constraints.NotNull Instant calledAt,
                           @jakarta.validation.constraints.Pattern(regexp="CALLED|REMINDER_[123]") String phase,
                           @jakarta.validation.constraints.NotNull UUID ownerId) {}
    public record RampConfirmation(@jakarta.validation.constraints.NotNull Boolean open) {}
    public record Recognition(@jakarta.validation.constraints.Positive long plateLogId) {}
    public record UnloadingConfirmation(@jakarta.validation.constraints.Positive long vehicleId,
                                        @jakarta.validation.constraints.Positive long plateLogId) {}
    // 기존 호출 목록 형식은 유지하고 view=STATUS를 요청할 때만 준비·재계산 상태를 함께 제공한다.
    public record Status(long stopId, boolean entryClosed, String rampState, String readiness,
                         Long currentCallId, Long approvedPlanId, Long replanJobId, String replanState,
                         java.util.List<Call> calls) {}
    // 노쇼 상태가 커밋된 뒤 재배치를 실행하기 위한 내부 이벤트이며 DB 테이블이 아니다.
    public record DecisionRecorded(long stop, long vesselActor, boolean noShow) {}
}
