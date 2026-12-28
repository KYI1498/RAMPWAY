-- Read-only verification of RWX123 synthetic data.
WITH v AS (SELECT id, operation_date FROM public.voyages WHERE status_reason='RWX123'
             AND operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'),
r AS (SELECT r.* FROM public.reservations r JOIN v ON v.id=r.voyage_id),
p AS (SELECT p.* FROM public.placement_plans p JOIN v ON v.id=p.voyage_id)
SELECT 'reservations' AS table_name, count(*) AS rows FROM r
UNION ALL SELECT 'passengers',count(*) FROM public.passengers x JOIN r ON r.id=x.reservation_id
UNION ALL SELECT 'reservation_vehicles',count(*) FROM public.reservation_vehicles x JOIN r ON r.id=x.reservation_id
UNION ALL SELECT 'payments',count(*) FROM public.payments x JOIN r ON r.id=x.reservation_id
UNION ALL SELECT 'refunds',count(*) FROM public.refunds x JOIN public.payments y ON y.id=x.payment_id JOIN r ON r.id=y.reservation_id
UNION ALL SELECT 'placement_jobs',count(*) FROM public.placement_jobs x JOIN v ON v.id=x.voyage_id
UNION ALL SELECT 'placement_plans',count(*) FROM p
UNION ALL SELECT 'vehicle_placements',count(*) FROM public.vehicle_placements x JOIN p ON p.id=x.placement_plan_id
UNION ALL SELECT 'unplaced_vehicles',count(*) FROM public.unplaced_vehicles x JOIN p ON p.id=x.placement_plan_id
UNION ALL SELECT 'plate_logs',count(*) FROM public.plate_logs x JOIN v ON v.id=x.voyage_id
UNION ALL SELECT 'vehicle_events',count(*) FROM public.vehicle_events x JOIN v ON v.id=x.voyage_id
UNION ALL SELECT 'passenger_events',count(*) FROM public.passenger_events x JOIN v ON v.id=x.voyage_id
ORDER BY 1;

SELECT date_trunc('month',operation_date)::date AS month, status, count(*) AS voyages
FROM public.voyages WHERE status_reason='RWX123'
GROUP BY 1,2 ORDER BY 1,2;

-- Expected zero in each column.
SELECT
  (SELECT count(*) FROM public.vehicle_placements x JOIN public.placement_plans p ON p.id=x.placement_plan_id
    JOIN public.reservation_vehicles rv ON rv.id=x.reservation_vehicle_id
    JOIN public.voyages v ON v.id=p.voyage_id WHERE v.status_reason='RWX123'
    AND (rv.voyage_id<>p.voyage_id OR x.vessel_id<>v.vessel_id OR x.weight_kg IS DISTINCT FROM rv.actual_weight_kg)) AS bad_placements,
  (SELECT count(*) FROM public.reservations r JOIN public.voyages v ON v.id=r.voyage_id
    JOIN public.voyage_stops b ON b.id=r.boarding_stop_id JOIN public.voyage_stops a ON a.id=r.alighting_stop_id
    WHERE v.status_reason='RWX123' AND (b.voyage_id<>v.id OR a.voyage_id<>v.id
      OR b.stop_order<>r.boarding_stop_order OR a.stop_order<>r.alighting_stop_order)) AS bad_stops;
