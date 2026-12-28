-- Read-only. Inspect the RWX123 guard and locate existing plans.
SELECT
  (SELECT count(*) FROM public.voyages WHERE status_reason='RWX123') AS marked_voyages,
  (SELECT count(*) FROM public.voyages WHERE voyage_number LIKE 'RWX123-%') AS named_voyages,
  (SELECT count(DISTINCT operation_date) FROM public.voyages WHERE status_reason='RWX123') AS distinct_days,
  (SELECT count(*) FROM public.reservations r JOIN public.voyages v ON v.id=r.voyage_id
    WHERE v.status_reason='RWX123') AS reservations,
  (SELECT count(*) FROM public.placement_plans p JOIN public.voyages v ON v.id=p.voyage_id
    WHERE v.status_reason='RWX123') AS plans,
  (SELECT count(*) FROM public.placement_jobs j JOIN public.voyages v ON v.id=j.voyage_id
    WHERE v.status_reason='RWX123') AS jobs,
  EXISTS (SELECT 1 FROM public.vessels WHERE vessel_code='RWX123-S40') AS demo_vessel_exists;

-- All plan locations, including non-RWX123 plans. DRAFT appears first.
SELECT v.operation_date, v.id AS voyage_id, v.voyage_number, sh.name AS vessel_name,
       s.stop_order, p.id AS plan_id, p.status AS plan_status,
       (SELECT count(*) FROM public.vehicle_placements x WHERE x.placement_plan_id=p.id) AS placed,
       'http://127.0.0.1:5174/admin/vessel?date=' || v.operation_date::text
       || '&voyageId=' || v.id || '&stopId=' || s.id || '&planId=' || p.id || '&sceneView=plan' AS admin_url
FROM public.placement_plans p
JOIN public.voyages v ON v.id=p.voyage_id
JOIN public.voyage_stops s ON s.id=p.voyage_stop_id
JOIN public.vessels sh ON sh.id=v.vessel_id
ORDER BY CASE p.status WHEN 'DRAFT' THEN 0 WHEN 'APPROVED' THEN 1 ELSE 2 END,
         v.operation_date,v.voyage_number,s.stop_order,p.id;
