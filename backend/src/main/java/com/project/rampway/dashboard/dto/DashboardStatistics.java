package com.project.rampway.dashboard.dto;

import java.math.BigDecimal;

/** 최고 관리자 대시보드의 매출, 예약, 결제 및 AI 작업 집계입니다. */
public record DashboardStatistics(Revenue revenue, Reservations reservations, Payments payments, AiJobs aiJobs) {
    public record Revenue(BigDecimal grossPaidAmount, BigDecimal refundedAmount, BigDecimal netPaidAmount) {}

    public record Reservations(long total, long pending, long confirmed, long partiallyCancelled,
                               long cancelled, long expired, long completed) {}

    public record Payments(long total, long pending, long paid, long failed, long partiallyRefunded,
                           long refunded, long cancelled, long completedRefunds) {}

    public record AiJobs(long total, long queued, long running, long succeeded, long failed, long cancelled) {}
}
