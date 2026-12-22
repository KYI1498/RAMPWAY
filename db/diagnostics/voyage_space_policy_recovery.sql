-- 검토 후 pgAdmin에서 같은 세션으로 실행하세요. 운영 데이터에는 자동 적용하지 않습니다.
-- 1. 누락 현황과 복구 대상 확인
SELECT v.id, v.voyage_number, v.status, v.vessel_id, v.online_booking_closes_at,
       count(d.id) FILTER (WHERE d.status = 'ACTIVE') AS active_decks,
       sum(d.usable_vehicle_area_mm2) FILTER (WHERE d.status = 'ACTIVE') AS usable_area_mm2
FROM public.voyages v
LEFT JOIN public.vessel_decks d ON d.vessel_id = v.vessel_id
WHERE v.vehicle_space_policy_snapshot IS NULL
GROUP BY v.id
ORDER BY v.id;

-- 2. 적용할 경우에만 아래 트랜잭션을 선택 실행하세요.
-- 예정 운항, 예약 마감 시각 존재, 모든 활성 갑판 면적 유효 조건으로 제한합니다.
-- 정책 비율 10/20 및 별도 확보 중량 0kg이 대상 선박에 적용되는지 먼저 확인하세요.
BEGIN;
CREATE TEMP TABLE voyage_policy_recovery_backup ON COMMIT PRESERVE ROWS AS
SELECT v.id, jsonb_build_object(
    'decks', jsonb_agg(jsonb_build_object('deckId', d.id,
        'usableVehicleAreaMm2', d.usable_vehicle_area_mm2) ORDER BY d.id),
    'whitelistPercent', 10, 'islandResidentPercent', 20,
    'whitelistReservedWeightKg', 0, 'islandResidentReservedWeightKg', 0
) AS proposed
FROM public.voyages v
JOIN public.vessel_decks d ON d.vessel_id = v.vessel_id AND d.status = 'ACTIVE'
WHERE v.vehicle_space_policy_snapshot IS NULL
  AND v.status = 'SCHEDULED' AND v.scheduled_departure_at > now()
  AND v.online_booking_closes_at IS NOT NULL
GROUP BY v.id
HAVING bool_and(d.usable_vehicle_area_mm2 IS NOT NULL AND d.usable_vehicle_area_mm2 > 0);

-- 적용 전 대상 확인. 필요한 운항만 남기려면 임시 테이블에서 제외하세요.
SELECT * FROM voyage_policy_recovery_backup ORDER BY id;
-- 검토 후 다음 UPDATE와 COMMIT을 별도 실행하세요.

-- UPDATE public.voyages v SET vehicle_space_policy_snapshot = b.proposed
-- FROM voyage_policy_recovery_backup b
-- WHERE v.id = b.id AND v.vehicle_space_policy_snapshot IS NULL
--   AND v.status = 'SCHEDULED' AND v.scheduled_departure_at > now()
--   AND v.online_booking_closes_at IS NOT NULL;
-- COMMIT;

-- 3. 적용 후 검증
-- SELECT v.id, v.vehicle_space_policy_snapshot = b.proposed AS matches
-- FROM public.voyages v JOIN voyage_policy_recovery_backup b ON b.id = v.id;
-- 롤백이 필요하면 같은 세션에서 아래를 검토 후 실행하세요.
-- 변경된 스냅샷은 덮어쓰지 않습니다. 이후 생성된 배치 작업은 별도 확인하세요.
-- BEGIN;
-- UPDATE public.voyages v SET vehicle_space_policy_snapshot = NULL
-- FROM voyage_policy_recovery_backup b
-- WHERE v.id = b.id AND v.vehicle_space_policy_snapshot = b.proposed;
-- COMMIT;
-- 적용하지 않을 경우에는 위 트랜잭션 끝에서 ROLLBACK 하세요.
