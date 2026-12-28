-- Read-only checks for the four standard daily slots.
WITH days AS (SELECT x::date AS day FROM generate_series(date '2026-12-01',date '2027-03-31',interval '1 day') x),
expected AS (SELECT day, slot, (CASE WHEN day < date '2027-01-01' THEN 'RW-DEC26-COPY-'
  WHEN day < date '2027-02-01' THEN 'RW-JAN27-' WHEN day < date '2027-03-01' THEN 'RW-FEB27-'
  ELSE 'RW-MAR27-' END)||to_char(day,'YYYYMMDD')||'-S'||slot AS code
  FROM days CROSS JOIN generate_series(1,4) slot),
actual AS (SELECT e.*,v.id FROM expected e LEFT JOIN public.voyages v
  ON v.voyage_number=e.code AND v.operation_date=e.day)
SELECT date_trunc('month',day)::date AS month, count(*) AS expected_slots,
  count(id) AS present_slots, count(DISTINCT day) FILTER (WHERE id IS NULL) AS days_with_missing_slots
FROM actual GROUP BY 1 ORDER BY 1;

SELECT v.operation_date, v.voyage_number,
  (SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id=v.id) AS stops,
  (SELECT count(*) FROM public.voyage_segments s WHERE s.voyage_id=v.id) AS segments
FROM public.voyages v
WHERE v.operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'
  AND v.voyage_number ~ '^RW-(DEC26-COPY|JAN27|FEB27|MAR27)-[0-9]{8}-S[1-4]$'
  AND ((SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id=v.id) <> 5
    OR (SELECT count(*) FROM public.voyage_segments s WHERE s.voyage_id=v.id) <> 4)
ORDER BY v.operation_date,v.voyage_number;

SELECT count(*) AS unassigned_standard_stops
FROM public.voyage_stops s JOIN public.voyages v ON v.id=s.voyage_id
WHERE v.operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'
  AND v.voyage_number = (CASE WHEN v.operation_date < date '2027-01-01' THEN 'RW-DEC26-COPY-'
    WHEN v.operation_date < date '2027-02-01' THEN 'RW-JAN27-'
    WHEN v.operation_date < date '2027-03-01' THEN 'RW-FEB27-' ELSE 'RW-MAR27-' END)
    || to_char(v.operation_date,'YYYYMMDD') || '-S' || substring(v.voyage_number from 'S([1-4])$')
  AND NOT EXISTS (SELECT 1 FROM public.stop_assignments a WHERE a.voyage_stop_id=s.id AND a.ended_at IS NULL);
