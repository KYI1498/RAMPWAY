-- One-time cleanup for two independently verified synthetic fixtures.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE voyages, voyage_stops, voyage_segments, reservations, reservation_vehicles,
  passengers, placement_plans, placement_jobs, vehicle_placements, unplaced_vehicles,
  vehicle_events, passenger_events, plate_logs, payments, stop_assignments, notices,
  guest_booking_sessions, guest_email_challenges IN SHARE ROW EXCLUSIVE MODE;
DO $guard$ BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
END $guard$;
CREATE TEMP TABLE extra_v ON COMMIT DROP AS SELECT id,voyage_number FROM voyages
WHERE vessel_id=1 AND ((id=578 AND voyage_number='TEST-V74-16')
  OR (id=1243 AND voyage_number='RWDEMO1797861630812'));
CREATE TEMP TABLE extra_r ON COMMIT DROP AS SELECT id FROM reservations WHERE voyage_id IN (SELECT id FROM extra_v);
CREATE TEMP TABLE extra_p ON COMMIT DROP AS SELECT id FROM placement_plans WHERE voyage_id IN (SELECT id FROM extra_v);
CREATE TEMP TABLE extra_j ON COMMIT DROP AS SELECT id FROM placement_jobs WHERE voyage_id IN (SELECT id FROM extra_v);
DO $guard$
BEGIN
  IF (SELECT count(*) FROM extra_v) <> 2 OR (SELECT count(*) FROM extra_r) <> 34
    OR (SELECT count(*) FROM extra_p) <> 5 OR (SELECT count(*) FROM extra_j) <> 5
    OR (SELECT count(*) FROM vehicle_placements WHERE voyage_id IN (SELECT id FROM extra_v)) <> 24
    OR (SELECT count(*) FROM vehicle_events WHERE voyage_id IN (SELECT id FROM extra_v)) <> 5
    OR (SELECT count(*) FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM extra_v)) <> 34
    OR EXISTS (SELECT 1 FROM reservations r JOIN extra_v v ON v.id=r.voyage_id
      WHERE r.booker_type <> 'GUEST' OR CASE WHEN v.id=578 THEN
        (r.reservation_number !~ '^TEST-V74-RW16-[0-9]{3}$' AND r.reservation_number !~ '^TEST-ISLAND-[0-9]{4}$')
        OR coalesce(r.change_details->>'testMarker','') NOT IN ('V74-RW16','V74-RW16-ISLAND')
      ELSE r.reservation_number !~ '^RWDEMO1797861630812-[ABCD]$'
        OR r.change_details->>'testMarker' IS DISTINCT FROM 'CODEX-RWDEMO-1246' END)
    OR EXISTS (SELECT 1 FROM reservation_vehicles rv WHERE rv.voyage_id IN (SELECT id FROM extra_v)
      AND CASE WHEN rv.voyage_id=578 THEN
        rv.spec_source <> 'MOCK_API' OR rv.plate_number !~ '^(V74RW[0-9]{3}|V74IS[0-9]{4})$'
      ELSE rv.plate_number !~ '^CDXMP1246[ABCD]$' END)
    OR EXISTS (SELECT 1 FROM placement_jobs WHERE previous_plan_id IN (SELECT id FROM extra_p)
      AND id NOT IN (SELECT id FROM extra_j))
    OR EXISTS (SELECT 1 FROM placement_plans WHERE (previous_plan_id IN (SELECT id FROM extra_p)
      OR job_id IN (SELECT id FROM extra_j)) AND id NOT IN (SELECT id FROM extra_p))
    OR EXISTS (SELECT 1 FROM reservations WHERE round_trip_root_id IN (SELECT id FROM extra_r)
      AND id NOT IN (SELECT id FROM extra_r))
    OR EXISTS (SELECT 1 FROM unplaced_vehicles WHERE voyage_id IN (SELECT id FROM extra_v))
    OR EXISTS (SELECT 1 FROM passenger_events WHERE voyage_id IN (SELECT id FROM extra_v))
    OR EXISTS (SELECT 1 FROM plate_logs WHERE voyage_id IN (SELECT id FROM extra_v))
    OR EXISTS (SELECT 1 FROM payments WHERE reservation_id IN (SELECT id FROM extra_r))
    OR EXISTS (SELECT 1 FROM guest_booking_sessions WHERE reservation_id IN (SELECT id FROM extra_r))
    OR EXISTS (SELECT 1 FROM guest_email_challenges WHERE reservation_id IN (SELECT id FROM extra_r))
    OR EXISTS (SELECT 1 FROM notices WHERE voyage_id IN (SELECT id FROM extra_v))
    OR EXISTS (SELECT 1 FROM stop_assignments a JOIN voyage_stops s ON s.id=a.voyage_stop_id
      WHERE s.voyage_id IN (SELECT id FROM extra_v))
  THEN RAISE EXCEPTION 'Unexpected legacy fixture state or external references'; END IF;
END $guard$;
DELETE FROM vehicle_events WHERE voyage_id IN (SELECT id FROM extra_v);
DELETE FROM vehicle_placements WHERE voyage_id IN (SELECT id FROM extra_v);
DELETE FROM placement_plans WHERE id IN (SELECT id FROM extra_p);
DELETE FROM placement_jobs WHERE id IN (SELECT id FROM extra_j);
DELETE FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM extra_v);
DELETE FROM passengers WHERE reservation_id IN (SELECT id FROM extra_r);
DELETE FROM reservations WHERE id IN (SELECT id FROM extra_r);
DELETE FROM voyage_segments WHERE voyage_id IN (SELECT id FROM extra_v);
DELETE FROM voyage_stops WHERE voyage_id IN (SELECT id FROM extra_v);
DELETE FROM voyages WHERE id IN (SELECT id FROM extra_v);
COMMIT;
