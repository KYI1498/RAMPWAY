package com.project.rampway.dashboard.repository;

import com.project.rampway.dashboard.dto.DashboardStatistics;
import com.project.rampway.dashboard.dto.DashboardStatistics.AiJobs;
import com.project.rampway.dashboard.dto.DashboardStatistics.Payments;
import com.project.rampway.dashboard.dto.DashboardStatistics.Reservations;
import com.project.rampway.dashboard.dto.DashboardStatistics.Revenue;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** 예약·결제·환불·배치 작업의 상태별 통계를 데이터베이스에서 집계합니다. */
@Repository
public class DashboardStatisticsRepository {
    private final JdbcClient jdbc;

    public DashboardStatisticsRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public DashboardStatistics totals() {
        return jdbc.sql("""
                with booking_counts as (
                    select count(*) as booking_total,
                        count(*) filter (where status = 'PENDING') as booking_pending,
                        count(*) filter (where status = 'CONFIRMED') as booking_confirmed,
                        count(*) filter (where status = 'PARTIALLY_CANCELLED') as booking_partial,
                        count(*) filter (where status = 'CANCELLED') as booking_cancelled,
                        count(*) filter (where status = 'EXPIRED') as booking_expired,
                        count(*) filter (where status = 'COMPLETED') as booking_completed
                    from reservations
                ), payment_counts as (
                    select count(*) as payment_total,
                        count(*) filter (where status = 'PENDING') as payment_pending,
                        count(*) filter (where status = 'PAID') as payment_paid,
                        count(*) filter (where status = 'FAILED') as payment_failed,
                        count(*) filter (where status = 'PARTIALLY_REFUNDED') as payment_partial,
                        count(*) filter (where status = 'REFUNDED') as payment_refunded,
                        count(*) filter (where status = 'CANCELLED') as payment_cancelled,
                        coalesce(sum(amount) filter (
                            where status in ('PAID', 'PARTIALLY_REFUNDED', 'REFUNDED')), 0) as gross_amount
                    from payments
                ), refund_totals as (
                    select count(*) as completed_refunds, coalesce(sum(refund_amount), 0) as refund_amount
                    from refunds where status = 'COMPLETED'
                ), ai_counts as (
                    select count(*) as ai_total,
                        count(*) filter (where status = 'QUEUED') as ai_queued,
                        count(*) filter (where status = 'RUNNING') as ai_running,
                        count(*) filter (where status = 'SUCCEEDED') as ai_succeeded,
                        count(*) filter (where status = 'FAILED') as ai_failed,
                        count(*) filter (where status = 'CANCELLED') as ai_cancelled
                    from placement_jobs
                )
                select booking_counts.*, payment_counts.*, refund_totals.*, ai_counts.*,
                    gross_amount - refund_amount as net_amount
                from booking_counts cross join payment_counts cross join refund_totals cross join ai_counts
                """).query((row, index) -> new DashboardStatistics(
                new Revenue(row.getBigDecimal("gross_amount"), row.getBigDecimal("refund_amount"),
                        row.getBigDecimal("net_amount")),
                new Reservations(row.getLong("booking_total"), row.getLong("booking_pending"),
                        row.getLong("booking_confirmed"), row.getLong("booking_partial"),
                        row.getLong("booking_cancelled"), row.getLong("booking_expired"),
                        row.getLong("booking_completed")),
                new Payments(row.getLong("payment_total"), row.getLong("payment_pending"),
                        row.getLong("payment_paid"), row.getLong("payment_failed"),
                        row.getLong("payment_partial"), row.getLong("payment_refunded"),
                        row.getLong("payment_cancelled"), row.getLong("completed_refunds")),
                new AiJobs(row.getLong("ai_total"), row.getLong("ai_queued"), row.getLong("ai_running"),
                        row.getLong("ai_succeeded"), row.getLong("ai_failed"), row.getLong("ai_cancelled"))
        )).single();
    }
}
