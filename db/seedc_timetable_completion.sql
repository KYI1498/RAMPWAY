BEGIN;
SET LOCAL lock_timeout = '5s';

-- 기존 seedc 시연 항차의 네 편 패턴을 보완한다. 다른 항차는 변경하지 않는다.
WITH single_days AS (
  SELECT operation_date, min(id) AS id
  FROM voyages
  WHERE voyage_number ~ '^seedc5e2914dd3-V[0-9]+$'
  GROUP BY operation_date HAVING count(*) = 1
), slots AS (
  SELECT * FROM (VALUES
    (2, time '10:30', 'SOI-ICN-1'),
    (3, time '12:40', 'ICN-SOI-2'),
    (4, time '15:20', 'SOI-ICN-2')
  ) AS s(slot, departure, route)
)
INSERT INTO voyages (vessel_id, voyage_number, operation_date, scheduled_departure_at,
                     scheduled_arrival_at, status, online_booking_closes_at)
SELECT v.vessel_id, v.voyage_number || '-' || s.route, v.operation_date,
       (v.operation_date + s.departure) AT TIME ZONE 'Asia/Seoul',
       ((v.operation_date + s.departure) AT TIME ZONE 'Asia/Seoul') + interval '140 minutes',
       CASE WHEN v.status = 'COMPLETED' THEN 'COMPLETED' ELSE 'SCHEDULED' END,
       ((v.operation_date + s.departure) AT TIME ZONE 'Asia/Seoul') - interval '1 day'
FROM single_days d JOIN voyages v ON v.id = d.id CROSS JOIN slots s
WHERE NOT EXISTS (SELECT 1 FROM voyages x WHERE x.voyage_number = v.voyage_number || '-' || s.route)
  AND NOT EXISTS (SELECT 1 FROM voyages x WHERE x.vessel_id = v.vessel_id AND x.operation_date = v.operation_date
      AND x.scheduled_departure_at = ((v.operation_date + s.departure) AT TIME ZONE 'Asia/Seoul'));

-- 기존 시연 기항지의 순서와 시간 간격을 재사용한다.
WITH template AS (
  SELECT s.*, v.scheduled_departure_at AS base
  FROM voyage_stops s JOIN voyages v ON v.id = s.voyage_id
  WHERE v.voyage_number = 'seedc5e2914dd3-V1'
), targets AS (
  SELECT v.* FROM voyages v
  WHERE v.voyage_number LIKE 'seedc5e2914dd3-%'
    AND NOT EXISTS (SELECT 1 FROM voyage_stops s WHERE s.voyage_id = v.id)
)
INSERT INTO voyage_stops (voyage_id, port_id, stop_order, scheduled_arrival_at,
                          scheduled_departure_at, boarding_allowed, alighting_allowed,
                          reservation_deadline_at, boarding_deadline_at, status)
SELECT v.id, CASE WHEN v.voyage_number LIKE '%SOI-ICN%' THEN r.port_id ELSE t.port_id END,
       t.stop_order, v.scheduled_departure_at + (t.scheduled_arrival_at - t.base),
       v.scheduled_departure_at + (t.scheduled_departure_at - t.base),
       t.boarding_allowed, t.alighting_allowed,
       CASE WHEN t.boarding_allowed THEN v.scheduled_departure_at - interval '1 day' END,
       CASE WHEN t.boarding_allowed THEN v.scheduled_departure_at + (t.scheduled_departure_at - t.base) - interval '10 minutes' END,
       CASE WHEN v.status = 'COMPLETED' THEN 'DEPARTED' ELSE 'SCHEDULED' END
FROM targets v CROSS JOIN template t
JOIN template r ON r.stop_order = 6 - t.stop_order;

INSERT INTO voyage_segments (voyage_id, departure_stop_id, arrival_stop_id, segment_order, status)
SELECT a.voyage_id, a.id, b.id, a.stop_order, 'OPEN'
FROM voyage_stops a JOIN voyage_stops b ON b.voyage_id = a.voyage_id AND b.stop_order = a.stop_order + 1
JOIN voyages v ON v.id = a.voyage_id
WHERE v.voyage_number LIKE 'seedc5e2914dd3-%'
  AND NOT EXISTS (SELECT 1 FROM voyage_segments s WHERE s.voyage_id = a.voyage_id AND s.segment_order = a.stop_order);
COMMIT;
