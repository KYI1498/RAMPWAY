-- Read-only. Lists all existing plans and direct admin links.
SELECT v.operation_date, v.voyage_number, sh.name AS vessel_name,
       s.stop_order, s.id AS stop_id, p.id AS plan_id, p.status AS plan_status,
       p.execution_mode,
       (SELECT count(*) FROM public.vehicle_placements x WHERE x.placement_plan_id=p.id) AS placed_vehicles,
       'http://127.0.0.1:5174/admin/vessel?date=' || v.operation_date::text
       || '&voyageId=' || v.id || '&stopId=' || s.id || '&planId=' || p.id || '&sceneView=plan' AS admin_url
FROM public.placement_plans p
JOIN public.voyages v ON v.id=p.voyage_id
JOIN public.voyage_stops s ON s.id=p.voyage_stop_id
JOIN public.vessels sh ON sh.id=v.vessel_id
WHERE v.operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'
ORDER BY CASE p.status WHEN 'DRAFT' THEN 0 WHEN 'APPROVED' THEN 1 ELSE 2 END,
         v.operation_date, v.voyage_number, s.stop_order, p.id;
