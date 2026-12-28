package com.project.rampway.plates.admin.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * plate_logs에 SUCCESS로 기록된 AI 번호판 인식 결과를 주기적으로 확인하여
 * reservation_vehicles.status 및 처리 시각을 자동 전환한다.
 * - ENTRY     : RESERVED   -> CHECKED_IN (checked_in_at, yard_state='WAITING')
 * - LOADING   : CHECKED_IN -> LOADED     (loaded_at)
 * - UNLOADING : LOADED     -> UNLOADED   (unloaded_at)
 */
@Component
public class PlateLogStatusSyncScheduler {

    private static final Logger log = LoggerFactory.getLogger(PlateLogStatusSyncScheduler.class);

    private final JdbcTemplate jdbc;

    public PlateLogStatusSyncScheduler(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelay = 1000)
    @Transactional
    public void syncRecognizedVehicles() {
        int checkedIn = jdbc.update("""
            UPDATE public.reservation_vehicles rv
            SET status = 'CHECKED_IN',
                checked_in_at = COALESCE(rv.checked_in_at, now()),
                yard_state = COALESCE(rv.yard_state, 'WAITING'),
                updated_at = now()
            WHERE rv.status = 'RESERVED'
              AND EXISTS (
                  SELECT 1
                  FROM public.plate_logs pl
                  WHERE pl.reservation_vehicle_id = rv.id
                    AND pl.status = 'SUCCESS'
                    AND pl.recognition_type = 'ENTRY'
              )
            """);

        int loaded = jdbc.update("""
            UPDATE public.reservation_vehicles rv
            SET status = 'LOADED',
                checked_in_at = COALESCE(rv.checked_in_at, now()),
                actual_weight_kg = COALESCE(rv.actual_weight_kg, rv.weight_kg),
                loaded_at = GREATEST(COALESCE(rv.loaded_at, now()), COALESCE(rv.checked_in_at, now())),
                updated_at = now()
            WHERE rv.status = 'CHECKED_IN'
              AND EXISTS (
                  SELECT 1
                  FROM public.plate_logs pl
                  WHERE pl.reservation_vehicle_id = rv.id
                    AND pl.status = 'SUCCESS'
                    AND pl.recognition_type = 'LOADING'
              )
            """);

        int unloaded = jdbc.update("""
            UPDATE public.reservation_vehicles rv
            SET status = 'UNLOADED',
                checked_in_at = COALESCE(rv.checked_in_at, now()),
                actual_weight_kg = COALESCE(rv.actual_weight_kg, rv.weight_kg),
                loaded_at = GREATEST(COALESCE(rv.loaded_at, now()), COALESCE(rv.checked_in_at, now())),
                unloaded_at = GREATEST(COALESCE(rv.unloaded_at, now()), COALESCE(rv.loaded_at, now())),
                updated_at = now()
            WHERE rv.status = 'LOADED'
              AND EXISTS (
                  SELECT 1
                  FROM public.plate_logs pl
                  WHERE pl.reservation_vehicle_id = rv.id
                    AND pl.status = 'SUCCESS'
                    AND pl.recognition_type = 'UNLOADING'
              )
            """);

        if (checkedIn > 0 || loaded > 0 || unloaded > 0) {
            log.info("plate_logs 자동 상태 전환 완료: CHECKED_IN={}, LOADED={}, UNLOADED={}",
                    checkedIn, loaded, unloaded);
        }
    }
}
