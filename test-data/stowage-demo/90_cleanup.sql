-- psql only. Default is a read-only preview. See README before enabling deletion.
\set ON_ERROR_STOP on
\if :{?confirm_cleanup}
\else
  \set confirm_cleanup false
\endif
\if :confirm_cleanup
  \if :{?fixture}
  \else
    \set fixture missing
  \endif
BEGIN;
SET LOCAL lock_timeout = '5s';
SELECT set_config('codex.demo_fixture', :'fixture', true);
-- Serialize with fixture creation and block concurrent changes to the target rows.
LOCK TABLE public.voyages IN SHARE ROW EXCLUSIVE MODE;
DO $guard$
BEGIN
  IF current_database() <> 'rampway'
     OR current_setting('codex.demo_fixture') NOT IN ('1246','1248')
  THEN RAISE EXCEPTION 'Expected rampway and fixture=1246 or 1248'; END IF;
END $guard$;
CREATE TEMP TABLE demo_v ON COMMIT DROP AS
SELECT id FROM public.voyages WHERE vessel_id=1 AND voyage_number=
  CASE current_setting('codex.demo_fixture') WHEN '1246' THEN 'RWDEMO1797861630812'
       WHEN '1248' THEN 'CODEX-STERN40-DEMO-20261224' END;
DO $guard$
BEGIN
  IF (SELECT count(*) FROM demo_v) <> 1 THEN RAISE EXCEPTION 'Fixture not uniquely identified'; END IF;
END $guard$;
-- Lock the voyage and its descendants before inspecting the scope.
SELECT id FROM public.voyages WHERE id IN (SELECT id FROM demo_v) FOR UPDATE;
CREATE TEMP TABLE demo_s ON COMMIT DROP AS SELECT id FROM public.voyage_stops WHERE voyage_id IN (SELECT id FROM demo_v);
CREATE TEMP TABLE demo_r ON COMMIT DROP AS SELECT id FROM public.reservations WHERE voyage_id IN (SELECT id FROM demo_v);
CREATE TEMP TABLE demo_rv ON COMMIT DROP AS SELECT id FROM public.reservation_vehicles WHERE voyage_id IN (SELECT id FROM demo_v);
CREATE TEMP TABLE demo_p ON COMMIT DROP AS SELECT id FROM public.placement_plans WHERE voyage_id IN (SELECT id FROM demo_v);
CREATE TEMP TABLE demo_j ON COMMIT DROP AS SELECT id FROM public.placement_jobs WHERE voyage_id IN (SELECT id FROM demo_v);
SELECT id FROM public.reservations WHERE id IN (SELECT id FROM demo_r) FOR UPDATE;
SELECT id FROM public.reservation_vehicles WHERE id IN (SELECT id FROM demo_rv) FOR UPDATE;
DO $guard$
DECLARE f text := current_setting('codex.demo_fixture');
BEGIN
  IF (SELECT count(*) FROM demo_s) <> CASE f WHEN '1246' THEN 4 ELSE 5 END
     OR (SELECT count(*) FROM demo_r) <> CASE f WHEN '1246' THEN 4 ELSE 27 END
     OR (SELECT count(*) FROM demo_rv) <> CASE f WHEN '1246' THEN 4 ELSE 27 END
     OR EXISTS (SELECT 1 FROM public.reservations r WHERE r.id IN (SELECT id FROM demo_r)
       AND (r.booker_type <> 'GUEST' OR CASE WHEN f='1246' THEN
         r.reservation_number NOT IN ('RWDEMO1797861630812-A','RWDEMO1797861630812-B',
                                      'RWDEMO1797861630812-C','RWDEMO1797861630812-D')
         OR (r.change_details->>'testMarker' IS DISTINCT FROM 'CODEX-RWDEMO-1246'
             AND NOT (r.voyage_id=1246 AND r.change_details->>'testMarker' IS NULL))
       ELSE r.reservation_number NOT IN
         (SELECT 'CODEX-S40-20261224-'||lpad(n::text,3,'0') FROM generate_series(1,27) n)
         OR r.change_details->>'testMarker' IS DISTINCT FROM 'CODEX-S40-20261224' END))
     OR EXISTS (SELECT 1 FROM public.reservation_vehicles WHERE id IN (SELECT id FROM demo_rv)
                 AND reservation_id NOT IN (SELECT id FROM demo_r))
     OR EXISTS (SELECT 1 FROM public.reservations r WHERE r.id IN (SELECT id FROM demo_r)
       AND ((SELECT count(*) FROM public.passengers p WHERE p.reservation_id=r.id) <> 1
         OR (SELECT count(*) FROM public.reservation_vehicles v WHERE v.reservation_id=r.id) <> 1))
     OR EXISTS (SELECT 1 FROM public.reservation_vehicles v WHERE v.id IN (SELECT id FROM demo_rv)
       AND NOT EXISTS (SELECT 1 FROM public.passengers p
         WHERE p.id=v.driver_passenger_id AND p.reservation_id=v.reservation_id))
     OR (f='1246' AND EXISTS (
       SELECT 1 FROM public.reservations r JOIN public.reservation_vehicles v ON v.reservation_id=r.id
       WHERE r.id IN (SELECT id FROM demo_r) AND r.change_details->>'testMarker' IS NULL
         AND (r.voyage_id <> 1246 OR v.id <> CASE r.reservation_number
           WHEN 'RWDEMO1797861630812-A' THEN 11801 WHEN 'RWDEMO1797861630812-B' THEN 11802
           WHEN 'RWDEMO1797861630812-C' THEN 11803 WHEN 'RWDEMO1797861630812-D' THEN 11804 END)))
     OR EXISTS (SELECT 1 FROM public.payments WHERE reservation_id IN (SELECT id FROM demo_r))
     OR EXISTS (SELECT 1 FROM public.guest_booking_sessions WHERE reservation_id IN (SELECT id FROM demo_r))
     OR EXISTS (SELECT 1 FROM public.guest_email_challenges WHERE reservation_id IN (SELECT id FROM demo_r))
     OR EXISTS (SELECT 1 FROM public.plate_logs WHERE voyage_id IN (SELECT id FROM demo_v))
     OR EXISTS (SELECT 1 FROM public.stop_assignments WHERE voyage_stop_id IN (SELECT id FROM demo_s))
     OR EXISTS (SELECT 1 FROM public.notices WHERE voyage_id IN (SELECT id FROM demo_v))
     OR EXISTS (SELECT 1 FROM public.reservations WHERE round_trip_root_id IN (SELECT id FROM demo_r)
                 AND id NOT IN (SELECT id FROM demo_r))
     OR EXISTS (SELECT 1 FROM public.placement_jobs WHERE previous_plan_id IN (SELECT id FROM demo_p)
                 AND id NOT IN (SELECT id FROM demo_j))
     OR EXISTS (SELECT 1 FROM public.placement_plans WHERE previous_plan_id IN (SELECT id FROM demo_p)
                 AND id NOT IN (SELECT id FROM demo_p))
  THEN RAISE EXCEPTION 'Unexpected fixture contents or external references; review manually'; END IF;
END $guard$;
-- Only the explicitly selected synthetic voyage and its generated history are removed.
DELETE FROM public.vehicle_events WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM public.passenger_events WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM public.unplaced_vehicles WHERE placement_plan_id IN (SELECT id FROM demo_p);
DELETE FROM public.vehicle_placements WHERE placement_plan_id IN (SELECT id FROM demo_p);
UPDATE public.placement_jobs SET previous_plan_id=NULL
  WHERE id IN (SELECT id FROM demo_j) AND previous_plan_id IN (SELECT id FROM demo_p);
DELETE FROM public.placement_plans WHERE id IN (SELECT id FROM demo_p);
DELETE FROM public.placement_jobs WHERE id IN (SELECT id FROM demo_j);
DELETE FROM public.reservation_vehicles WHERE id IN (SELECT id FROM demo_rv);
DELETE FROM public.passengers WHERE reservation_id IN (SELECT id FROM demo_r);
DELETE FROM public.reservations WHERE id IN (SELECT id FROM demo_r);
DELETE FROM public.voyage_segments WHERE voyage_id IN (SELECT id FROM demo_v);
DELETE FROM public.voyage_stops WHERE id IN (SELECT id FROM demo_s);
DELETE FROM public.voyages WHERE id IN (SELECT id FROM demo_v);
COMMIT;
\else
BEGIN READ ONLY;
SELECT v.id,v.voyage_number,v.status,
  (SELECT count(*) FROM public.reservations r WHERE r.voyage_id=v.id) AS reservations,
  (SELECT count(*) FROM public.reservation_vehicles r WHERE r.voyage_id=v.id) AS vehicles,
  (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id=v.id) AS plans,
  (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id=v.id) AS jobs,
  (SELECT count(*) FROM public.vehicle_events e WHERE e.voyage_id=v.id) AS vehicle_events
FROM public.voyages v WHERE v.vessel_id=1
  AND v.voyage_number IN ('RWDEMO1797861630812','CODEX-STERN40-DEMO-20261224') ORDER BY v.id;
ROLLBACK;
\echo 'Preview only. Nothing deleted.'
\endif
