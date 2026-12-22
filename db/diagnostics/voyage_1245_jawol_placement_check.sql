-- Read-only preflight for voyage 1245, Jawol stop 6216. No data is changed.
BEGIN TRANSACTION READ ONLY;

SELECT s.id, s.voyage_id, s.stop_order, s.status, s.ramp_state, s.ramp_closed_at,
       g.id AS segment_id, g.status AS segment_status,
       g.placement_input_revision, g.whitelist_released_at,
       g.island_resident_released_at
FROM public.voyage_stops s
LEFT JOIN public.voyage_segments g
  ON g.voyage_id = s.voyage_id AND g.departure_stop_id = s.id
WHERE s.voyage_id = 1245 AND s.id = 6216;

-- Current stop plus vehicles already loaded. Future boarding is identified separately.
SELECT rv.id, rv.plate_number, rv.status, rv.yard_state, rv.allocated_space_pool,
       rv.weight_kg, rv.actual_weight_kg, rv.vehicle_model_id,
       rv.length_mm, rv.width_mm, rv.height_mm, r.status AS reservation_status,
       r.boarding_stop_id, r.alighting_stop_id,
       CASE WHEN rv.status = 'LOADED' THEN 'RETAINED_CHECK_POSITION'
            WHEN r.boarding_stop_id <> 6216 THEN 'OTHER_STOP'
            WHEN rv.status <> 'CHECKED_IN' THEN 'CHECK_IN_REQUIRED'
            WHEN rv.actual_weight_kg IS NULL THEN 'WEIGHING_REQUIRED'
            WHEN rv.yard_state = 'TEMP_EXIT' THEN 'TEMP_EXIT'
            ELSE 'CHECK_ELIGIBILITY' END AS preflight
FROM public.reservation_vehicles rv
JOIN public.reservations r ON r.id = rv.reservation_id AND r.voyage_id = rv.voyage_id
WHERE rv.voyage_id = 1245 AND rv.id IN (11823,11825,11854,11855,11826,11856)
ORDER BY rv.id;

SELECT p.id, p.status, p.job_id, p.revision, p.total_vehicle_count,
       p.total_vehicle_weight_kg, p.validation_result,
       j.status AS job_status, j.execution_mode
FROM public.placement_plans p
LEFT JOIN public.placement_jobs j ON j.id = p.job_id AND j.voyage_id = p.voyage_id
WHERE p.voyage_id = 1245 AND p.voyage_stop_id = 6216
ORDER BY p.id;

SELECT vp.placement_plan_id, vp.reservation_vehicle_id, vp.vessel_deck_id,
       vp.x_mm, vp.y_mm, vp.rotation_deg, vp.is_fixed, vp.weight_kg
FROM public.vehicle_placements vp
JOIN public.placement_plans p ON p.id = vp.placement_plan_id AND p.voyage_id = vp.voyage_id
WHERE p.voyage_id = 1245 AND p.voyage_stop_id = 6216
ORDER BY vp.placement_plan_id, vp.loading_order;

SELECT id, status, execution_mode, input_snapshot
FROM public.placement_jobs
WHERE voyage_id = 1245 AND voyage_stop_id = 6216 AND id = 102;
COMMIT;
