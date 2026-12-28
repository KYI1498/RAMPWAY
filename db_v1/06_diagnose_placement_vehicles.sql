-- Read-only. One row per stop for standard and linked-demo voyages.
-- Eligible matches PlacementInputService.findVehicles filtering.
SELECT v.operation_date, v.id AS voyage_id, v.voyage_number, v.status AS voyage_status,
       s.stop_order, s.id AS stop_id,
       count(rv.id) AS vehicle_rows,
       count(rv.id) FILTER (WHERE
         (rv.status = 'LOADED' OR (r.status IN ('CONFIRMED','PARTIALLY_CANCELLED')
           AND r.alighting_stop_order >= s.stop_order))
         AND rv.status IN ('RESERVED','CHECKED_IN','LOADED')) AS eligible_vehicles
FROM public.voyages v
JOIN public.voyage_stops s ON s.voyage_id = v.id
LEFT JOIN public.reservation_vehicles rv ON rv.voyage_id = v.id
LEFT JOIN public.reservations r ON r.id = rv.reservation_id
WHERE v.operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'
  AND (v.voyage_number ~ '^RW-(DEC26-COPY|JAN27|FEB27|MAR27)-[0-9]{8}-S[1-4]$'
       OR v.status_reason = 'RWX123')
GROUP BY v.operation_date, v.id, v.voyage_number, v.status, s.stop_order, s.id
ORDER BY v.operation_date, v.voyage_number, s.stop_order;
