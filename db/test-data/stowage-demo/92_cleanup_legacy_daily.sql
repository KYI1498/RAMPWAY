-- Development DB only. Exact legacy fixture cleanup. Mixed voyage 867 is intentionally preserved.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE voyages, voyage_stops, voyage_segments, reservations, reservation_vehicles,
  passengers, placement_plans, placement_jobs, vehicle_placements, vehicle_events,
  passenger_events, plate_logs, payments, stop_assignments, notices, unplaced_vehicles,
  guest_booking_sessions, guest_email_challenges IN SHARE ROW EXCLUSIVE MODE;
DO $guard$
BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
END $guard$;
CREATE TEMP TABLE legacy_v ON COMMIT DROP AS
SELECT id,voyage_number FROM voyages
WHERE (voyage_number ~ '^TEST-V74-DAILY-[0-9]{8}$' AND id <> 867)
   OR voyage_number = 'CODEX-STERN40-DEMO-20261224';
CREATE TEMP TABLE legacy_r ON COMMIT DROP AS
SELECT id FROM reservations WHERE voyage_id IN (SELECT id FROM legacy_v);
CREATE TEMP TABLE legacy_p ON COMMIT DROP AS
SELECT id FROM placement_plans WHERE voyage_id IN (SELECT id FROM legacy_v);
DO $guard$
BEGIN
  IF (SELECT count(*) FROM legacy_v) <> 376
    OR (SELECT count(*) FROM legacy_r) <> 11277
    OR (SELECT count(*) FROM legacy_p) <> 375
    OR (SELECT count(*) FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM legacy_v)) <> 11277
    OR EXISTS (
      SELECT 1 FROM reservations r JOIN legacy_v v ON v.id=r.voyage_id
      WHERE r.booker_type <> 'GUEST' OR
        CASE WHEN v.voyage_number LIKE 'TEST-V74-DAILY-%' THEN
          r.reservation_number !~ '^TEST-DAILY-[0-9]{10}$'
          OR r.change_details->>'testMarker' IS DISTINCT FROM 'V74-ADMIN-DAILY'
        ELSE r.reservation_number !~ '^CODEX-S40-20261224-[0-9]{3}$'
          OR r.change_details->>'testMarker' IS DISTINCT FROM 'CODEX-S40-20261224' END)
    OR EXISTS (
      SELECT 1 FROM reservation_vehicles rv JOIN reservations r ON r.id=rv.reservation_id
      JOIN legacy_v v ON v.id=r.voyage_id
      WHERE v.voyage_number LIKE 'TEST-V74-DAILY-%'
        AND (rv.plate_number !~ '^V74D[0-9]{10}$' OR rv.spec_source IS DISTINCT FROM 'MOCK_API'))
    OR EXISTS (SELECT 1 FROM placement_jobs WHERE voyage_id IN (SELECT id FROM legacy_v)
                   OR previous_plan_id IN (SELECT id FROM legacy_p))
    OR EXISTS (SELECT 1 FROM placement_plans WHERE previous_plan_id IN (SELECT id FROM legacy_p)
                   AND voyage_id NOT IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM reservations WHERE round_trip_root_id IN (SELECT id FROM legacy_r)
                   AND id NOT IN (SELECT id FROM legacy_r))
    OR EXISTS (SELECT 1 FROM vehicle_events WHERE voyage_id IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM passenger_events WHERE voyage_id IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM plate_logs WHERE voyage_id IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM payments WHERE reservation_id IN (SELECT id FROM legacy_r))
    OR EXISTS (SELECT 1 FROM guest_booking_sessions WHERE reservation_id IN (SELECT id FROM legacy_r))
    OR EXISTS (SELECT 1 FROM guest_email_challenges WHERE reservation_id IN (SELECT id FROM legacy_r))
    OR EXISTS (SELECT 1 FROM stop_assignments a JOIN voyage_stops s ON s.id=a.voyage_stop_id
                 WHERE s.voyage_id IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM notices WHERE voyage_id IN (SELECT id FROM legacy_v))
    OR EXISTS (SELECT 1 FROM unplaced_vehicles WHERE placement_plan_id IN (SELECT id FROM legacy_p))
  THEN RAISE EXCEPTION 'Legacy fixture changed or has external references; review before deleting'; END IF;
END $guard$;
DELETE FROM vehicle_placements WHERE voyage_id IN (SELECT id FROM legacy_v);
DELETE FROM placement_plans WHERE id IN (SELECT id FROM legacy_p);
DELETE FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM legacy_v);
DELETE FROM passengers WHERE reservation_id IN (SELECT id FROM legacy_r);
DELETE FROM reservations WHERE id IN (SELECT id FROM legacy_r);
DELETE FROM voyage_segments WHERE voyage_id IN (SELECT id FROM legacy_v);
DELETE FROM voyage_stops WHERE voyage_id IN (SELECT id FROM legacy_v);
DELETE FROM voyages WHERE id IN (SELECT id FROM legacy_v);
COMMIT;
