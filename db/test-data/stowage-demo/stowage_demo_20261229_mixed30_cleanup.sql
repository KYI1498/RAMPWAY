-- psql only. Default is a read-only preview. Delete only the marked 2026-12-29 fixture.
-- Example: psql -X -d rampway -v confirm_cleanup=true -f .\stowage_demo_20261229_mixed30_cleanup.sql
\set ON_ERROR_STOP on
\if :{?confirm_cleanup}
\else
  \set confirm_cleanup false
\endif
\if :confirm_cleanup
BEGIN;
SET LOCAL lock_timeout='5s';
LOCK TABLE public.vehicle_models,public.voyages,public.voyage_stops,public.voyage_segments,
  public.reservations,public.passengers,public.reservation_vehicles,public.vehicles,
  public.placement_plans,public.placement_jobs,public.vehicle_placements,public.unplaced_vehicles,
  public.vehicle_events,public.passenger_events,public.plate_logs,public.payments,
  public.guest_booking_sessions,public.guest_email_challenges,public.stop_assignments,public.notices
  IN SHARE ROW EXCLUSIVE MODE;
DO $cleanup$
DECLARE
  demo_v bigint[];
  demo_r bigint[];
  demo_rv bigint[];
  demo_s bigint[];
  demo_p bigint[];
  demo_j bigint[];
  demo_models bigint[];
  demo_w bigint[];
BEGIN
  IF current_database()<>'rampway' THEN RAISE EXCEPTION 'Expected development database rampway'; END IF;
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_v FROM public.voyages
    WHERE vessel_id=1 AND voyage_number='TEST-V74-MIXED30-20261229'
      AND status_reason='ADMIN_TEST_MIXED30_20261229';
  IF cardinality(demo_v)>1 THEN RAISE EXCEPTION 'Fixture voyage marker is not unique'; END IF;
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_r FROM public.reservations
    WHERE voyage_id=ANY(demo_v) AND change_details->>'testMarker'='V74-MIXED30-20261229';
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_rv FROM public.reservation_vehicles
    WHERE voyage_id=ANY(demo_v);
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_s FROM public.voyage_stops
    WHERE voyage_id=ANY(demo_v);
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_p FROM public.placement_plans
    WHERE voyage_id=ANY(demo_v);
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_j FROM public.placement_jobs
    WHERE voyage_id=ANY(demo_v);
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_models FROM public.vehicle_models
    WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM');
  SELECT coalesce(array_agg(id),ARRAY[]::bigint[]) INTO demo_w FROM public.vehicles
    WHERE whitelist_organization='V74 MIXED30 20261229'
      AND plate_number ~ '^CDX20261229[0-9]{2}$';

  IF cardinality(demo_v)=1 AND (
       (SELECT count(*) FROM public.voyage_stops WHERE voyage_id=ANY(demo_v))<>5
       OR (SELECT count(*) FROM public.reservations WHERE voyage_id=ANY(demo_v))<>30
       OR cardinality(demo_r)<>30 OR cardinality(demo_rv)<>30
       OR EXISTS (SELECT 1 FROM public.reservations WHERE voyage_id=ANY(demo_v)
          AND (booker_type<>'GUEST' OR change_details->>'testMarker'<>'V74-MIXED30-20261229'
            OR reservation_number !~ '^TEST-MIXED30-20261229-[0-9]{2}$'))
       OR EXISTS (SELECT 1 FROM public.reservation_vehicles WHERE voyage_id=ANY(demo_v)
          AND (status NOT IN ('CHECKED_IN','RESERVED','LOADED','UNLOADED','CANCELLED','NO_SHOW')
            OR plate_number !~ '^CDX20261229[0-9]{2}$'))
       OR EXISTS (SELECT 1 FROM public.reservation_vehicles rv
          WHERE rv.id=ANY(demo_rv) AND rv.reservation_id<>ALL(demo_r))
       OR EXISTS (SELECT 1 FROM public.reservations r WHERE r.id=ANY(demo_r)
          AND (SELECT count(*) FROM public.passengers p WHERE p.reservation_id=r.id)<>1)
       OR EXISTS (SELECT 1 FROM public.placement_jobs j WHERE j.id=ANY(demo_j)
          AND j.voyage_id<>ALL(demo_v))
       OR EXISTS (SELECT 1 FROM public.placement_plans p WHERE p.id=ANY(demo_p)
          AND p.voyage_id<>ALL(demo_v))
       OR EXISTS (SELECT 1 FROM public.placement_jobs j WHERE j.previous_plan_id=ANY(demo_p)
          AND j.id<>ALL(demo_j))
       OR EXISTS (SELECT 1 FROM public.placement_plans p WHERE p.previous_plan_id=ANY(demo_p)
          AND p.id<>ALL(demo_p))
       OR EXISTS (SELECT 1 FROM public.reservations r WHERE r.round_trip_root_id=ANY(demo_r)
          AND r.id<>ALL(demo_r))
    ) THEN RAISE EXCEPTION 'Fixture rows or external references differ; no data was deleted'; END IF;

  IF EXISTS (SELECT 1 FROM public.reservation_vehicles rv WHERE rv.vehicle_model_id=ANY(demo_models)
        AND rv.id<>ALL(demo_rv))
     OR EXISTS (SELECT 1 FROM public.reservation_vehicles rv
        WHERE (rv.vehicle_id=ANY(demo_w) OR rv.whitelist_vehicle_id=ANY(demo_w))
          AND rv.id<>ALL(demo_rv))
     OR EXISTS (SELECT 1 FROM public.vehicles v WHERE v.vehicle_model_id=ANY(demo_models)
        AND v.id<>ALL(demo_w)) THEN
    RAISE EXCEPTION 'Demo models are referenced outside this fixture; preserving them';
  END IF;

  DELETE FROM public.vehicle_events WHERE voyage_id=ANY(demo_v);
  DELETE FROM public.passenger_events WHERE voyage_id=ANY(demo_v);
  DELETE FROM public.unplaced_vehicles WHERE placement_plan_id=ANY(demo_p);
  DELETE FROM public.vehicle_placements WHERE placement_plan_id=ANY(demo_p);
  UPDATE public.placement_jobs SET previous_plan_id=NULL WHERE id=ANY(demo_j);
  UPDATE public.placement_plans SET previous_plan_id=NULL WHERE id=ANY(demo_p);
  DELETE FROM public.placement_plans WHERE id=ANY(demo_p);
  DELETE FROM public.placement_jobs WHERE id=ANY(demo_j);
  DELETE FROM public.plate_logs WHERE voyage_id=ANY(demo_v);
  DELETE FROM public.stop_assignments WHERE voyage_stop_id=ANY(demo_s);
  DELETE FROM public.notices WHERE voyage_id=ANY(demo_v);
  DELETE FROM public.payments WHERE reservation_id=ANY(demo_r);
  DELETE FROM public.guest_booking_sessions WHERE reservation_id=ANY(demo_r);
  DELETE FROM public.guest_email_challenges WHERE reservation_id=ANY(demo_r);
  UPDATE public.reservations SET round_trip_root_id=NULL WHERE id=ANY(demo_r);
  DELETE FROM public.reservation_vehicles WHERE id=ANY(demo_rv);
  DELETE FROM public.passengers WHERE reservation_id=ANY(demo_r);
  DELETE FROM public.reservations WHERE id=ANY(demo_r);
  DELETE FROM public.voyage_segments WHERE voyage_id=ANY(demo_v);
  DELETE FROM public.voyage_stops WHERE id=ANY(demo_s);
  DELETE FROM public.voyages WHERE id=ANY(demo_v);
  DELETE FROM public.vehicles WHERE id=ANY(demo_w);
  DELETE FROM public.vehicle_models WHERE id=ANY(demo_models)
    AND model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM');
END $cleanup$;
COMMIT;

SELECT (SELECT count(*) FROM public.voyages WHERE voyage_number='TEST-V74-MIXED30-20261229') AS remaining_voyages,
  (SELECT count(*) FROM public.reservations WHERE change_details->>'testMarker'='V74-MIXED30-20261229') AS remaining_reservations,
  (SELECT count(*) FROM public.reservation_vehicles WHERE plate_number ~ '^CDX20261229[0-9]{2}$') AS remaining_demo_vehicles,
  (SELECT count(*) FROM public.vehicle_models WHERE manufacturer='RAMPWAY DEMO'
    AND model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM')) AS remaining_demo_models;
\else
BEGIN READ ONLY;
SELECT v.id,v.voyage_number,v.status,
  (SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id=v.id) AS stops,
  (SELECT count(*) FROM public.reservations r WHERE r.voyage_id=v.id) AS reservations,
  (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id=v.id) AS vehicles,
  (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id=v.id) AS plans,
  (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id=v.id) AS jobs
FROM public.voyages v WHERE v.vessel_id=1 AND v.voyage_number='TEST-V74-MIXED30-20261229';
SELECT model_name,visual_model_key FROM public.vehicle_models
  WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM') ORDER BY model_name;
ROLLBACK;
\echo 'Preview only. Nothing deleted; pass -v confirm_cleanup=true to perform the guarded cleanup.'
\endif
