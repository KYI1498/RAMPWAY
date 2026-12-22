-- RAMPWAY 보호 구역 사전 검토. 읽기 전용이며 DB를 변경하지 않습니다.
-- V7.4 STERN_40은 WHITELIST / ISLAND_RESIDENT 빈 배열을 요구합니다.
-- 아래 예시 좌표는 면적 비교용이며 승인된 배치 구역이 아닙니다.
BEGIN READ ONLY;

SELECT d.id, d.vessel_id, d.deck_name, d.length_mm, d.width_mm,
       d.height_mm, d.usable_vehicle_area_mm2, d.layout_data,
       d.protected_vehicle_zones
FROM public.vessel_decks d
WHERE d.id = 1;

SELECT id, vessel_id, operation_date, vehicle_space_policy_snapshot
FROM public.voyages WHERE id = 1245;

SELECT id, segment_order, whitelist_released_at, island_resident_released_at
FROM public.voyage_segments WHERE voyage_id = 1245 ORDER BY segment_order;

SELECT 'WHITELIST' AS pool, -5800 AS x_min_mm, -2800 AS x_max_mm,
       6600 AS z_min_mm, 22508 AS z_max_mm, 47.724 AS area_m2
UNION ALL
SELECT 'ISLAND_RESIDENT', 2800, 5800, 6600, 38416, 95.448;
COMMIT;

-- 아래 UPDATE는 향후 물리 구역 계약과 경로 검증이 구현된 뒤에만 검토하십시오.
-- 현재 V7.4에서는 비어 있지 않은 배열을 거부합니다. 이 예시는 실행하지 마십시오.
-- 좌표 객체의 키도 향후 계약 확정이 필요합니다.
-- UPDATE public.vessel_decks SET protected_vehicle_zones = '{
--   "WHITELIST":[{"x_min_mm":-5800,"x_max_mm":-2800,"z_min_mm":6600,"z_max_mm":22508}],
--   "ISLAND_RESIDENT":[{"x_min_mm":2800,"x_max_mm":5800,"z_min_mm":6600,"z_max_mm":38416}]
-- }'::jsonb WHERE id = 1;
-- 운항 스냅샷은 별도 물리 구역 계약이 없어 UPDATE하지 않습니다.
