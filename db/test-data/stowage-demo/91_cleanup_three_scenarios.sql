-- Refuses to remove fixtures once plans or operational records exist.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE voyages, voyage_stops, voyage_segments, reservations, reservation_vehicles,
  passengers, vehicles, placement_plans, placement_jobs, vehicle_events, passenger_events,
  plate_logs, payments, stop_assignments, notices, guest_booking_sessions, guest_email_challenges
  IN SHARE ROW EXCLUSIVE MODE;
DO $guard$ BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
END $guard$;
CREATE TEMP TABLE demo_v ON COMMIT DROP AS SELECT id FROM voyages WHERE vessel_id=1 AND voyage_number IN
  ('RWDEMO3-COUNT-20280110','RWDEMO3-MIX-20280111','RWDEMO3-PORTS-20280112');
CREATE TEMP TABLE demo_r ON COMMIT DROP AS SELECT id FROM reservations WHERE voyage_id IN (SELECT id FROM demo_v);
CREATE TEMP TABLE demo_w ON COMMIT DROP AS SELECT id FROM vehicles
  WHERE plate_number IN ('CDX2803W01','CDX2803W02','CDX2803W03','CDX2803W04')
    AND whitelist_organization='RWDEMO3 synthetic' AND member_id IS NULL;
DO $guard$
BEGIN
  IF (SELECT count(*) FROM demo_v) <> 3 OR (SELECT count(*) FROM demo_r) <> 40
    OR (SELECT count(*) FROM demo_w) <> 4
    OR (SELECT count(*) FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM demo_v)) <> 40
    OR EXISTS (SELECT 1 FROM reservations WHERE id IN (SELECT id FROM demo_r)
      AND (change_details->>'testMarker' IS DISTINCT FROM 'RWDEMO3' OR reservation_number !~ '^RWDEMO3-[123]-[0-9]{2}$'))
    OR EXISTS (SELECT 1 FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM demo_v)
      AND (status <> 'CHECKED_IN' OR loaded_at IS NOT NULL OR unloaded_at IS NOT NULL OR plate_number !~ '^CDX280[123](G|W)[0-9]{2}$'))
    OR EXISTS (SELECT 1 FROM reservation_vehicles WHERE (whitelist_vehicle_id IN (SELECT id FROM demo_w)
      OR vehicle_id IN (SELECT id FROM demo_w)) AND voyage_id NOT IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM placement_plans WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM placement_jobs WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM vehicle_events WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM passenger_events WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM plate_logs WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM payments WHERE reservation_id IN (SELECT id FROM demo_r))
    OR EXISTS (SELECT 1 FROM guest_booking_sessions WHERE reservation_id IN (SELECT id FROM demo_r))
    OR EXISTS (SELECT 1 FROM guest_email_challenges WHERE reservation_id IN (SELECT id FROM demo_r))
    OR EXISTS (SELECT 1 FROM stop_assignments a JOIN voyage_stops s ON s.id=a.voyage_stop_id
      WHERE s.voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM notices WHERE voyage_id IN (SELECT id FROM demo_v))
    OR EXISTS (SELECT 1 FROM reservations WHERE round_trip_root_id IN (SELECT id FROM demo_r)
      AND id NOT IN (SELECT id FROM demo_r))
  THEN RAISE EXCEPTION 'Demo has changed or has external references; review before cleanup'; END IF;
END $guard$;
DELETE FROM reservation_vehicles WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM passengers WHERE reservation_id IN (SELECT id FROM demo_r);
DELETE FROM reservations WHERE id IN (SELECT id FROM demo_r);
DELETE FROM voyage_segments WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM voyage_stops WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM voyages WHERE id IN (SELECT id FROM demo_v);
DELETE FROM vehicles WHERE id IN (SELECT id FROM demo_w);
COMMIT;
