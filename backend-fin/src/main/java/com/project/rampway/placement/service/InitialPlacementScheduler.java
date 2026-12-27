package com.project.rampway.placement.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 온라인 마감이 지난 정책 항차의 첫 출항 배치 초안 작업을 한 번 등록한다.
@Component
public class InitialPlacementScheduler {
    private final JdbcTemplate jdbc;

    public InitialPlacementScheduler(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // AI 작업자가 요청을 가져갈 때 점유 목록을 새로 읽고 결과에 사용한 버전을 함께 저장한다.
    @Scheduled(fixedDelayString = "${rampway.placement.initial-job-delay-ms:60000}")
    public void queueClosedVoyages() {
        jdbc.update("""
            insert into placement_jobs (voyage_id, voyage_stop_id, request_source, execution_mode,
                                        request_key, input_snapshot, rules_version)
            select v.id, first_stop.id, 'SYSTEM', 'FINAL',
                   concat('online-close:', v.id, ':', first_stop.id),
                   jsonb_build_object('purpose','INITIAL_DRAFT','policy',v.vehicle_space_policy_snapshot,
                       'onlineBookingClosesAt',v.online_booking_closes_at,
                       'segmentRevisions',(select jsonb_agg(jsonb_build_object(
                           'segmentId',s.id,'revision',s.placement_input_revision) order by s.segment_order)
                           from voyage_segments s where s.voyage_id = v.id)),
                   'booking-space-v5'
            from voyages v
            join lateral (select id from voyage_stops where voyage_id = v.id
                and scheduled_departure_at is not null order by stop_order limit 1) first_stop on true
            where v.vehicle_space_policy_snapshot is not null and v.online_booking_closes_at <= now()
              and v.scheduled_departure_at > now() and v.status in ('SCHEDULED','BOARDING','DELAYED')
              -- 시연 및 테스트 항차는 운영 자동 배치 작업에 등록하지 않는다.
              and coalesce(v.status_reason, '') <> 'STERN_40_DEMO'
              and v.voyage_number <> '에스트래픽호-20261230-0750'
              and v.voyage_number not like 'TEST-V74-DAILY-%'
            on conflict (request_key) do nothing
            """);
    }
}
