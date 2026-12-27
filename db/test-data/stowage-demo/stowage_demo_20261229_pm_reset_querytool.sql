-- RAMPWAY development demo reset: voyage 1259 only.
-- Run from pgAdmin Query Tool after reviewing the pre-reset result sets below.
-- This script has not been executed against any database.
--
-- Scope identity: voyage 1259 / S40-DEMO-20261229-PM / first stop 6266 /
-- plates 98시2901..98시2934. It deliberately does not target
-- TEST-V74-MIXED30-20261229 or any row by model ID alone.
--
-- Preserves IDs, reservations, passengers, vehicles, models, specifications,
-- check-in timestamps, measured weights, route, and scheduled times. Deletes
-- plans/jobs/placement rows/unplaced rows and route proofs stored in plan JSON,
-- plus post-seed load/unload/TTS and passenger board/alight events. Restores
-- lifecycle states to the ADD-fixture contract: voyage/stops SCHEDULED,
-- reservations CONFIRMED, passengers RESERVED, vehicles CHECKED_IN/WAITING.
--
-- The exact PM ADD SQL is not present in the checked-in test-data folder or
-- Git history. Therefore this file verifies the known 34-vehicle manifest and
-- known initial state contract before it changes anything. If the real ADD
-- fixture differs, the DO guard raises and the transaction must be rolled back.
--
-- The booking_protection_release trigger rejects erasing an already-recorded
-- protection release without its audit proof. To avoid disabling/bypassing that
-- trigger, this script aborts before mutations if a segment release exists.

-- Read-only preview. Verify exact identity and the protected legacy fixture.
SELECT v.id AS voyage_id,
       v.voyage_number,
       v.status AS voyage_status,
       v.actual_departure_at,
       v.actual_arrival_at,
       (SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id = v.id) AS stop_count,
       (SELECT count(*) FROM public.reservations r WHERE r.voyage_id = v.id) AS reservation_count,
       (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id = v.id) AS vehicle_count,
       (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id = v.id) AS plan_count,
       (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id = v.id) AS job_count,
       (SELECT count(*) FROM public.vehicle_events e WHERE e.voyage_id = v.id
          AND e.event_type IN ('LOAD', 'UNLOAD', 'TTS_CALL')) AS post_seed_vehicle_events,
       (SELECT count(*) FROM public.passenger_events e WHERE e.voyage_id = v.id) AS passenger_events
FROM public.voyages v
WHERE v.id = 1259 AND v.voyage_number = 'S40-DEMO-20261229-PM';

SELECT s.id AS stop_id, s.stop_order, s.status, s.actual_arrival_at,
       s.actual_departure_at, s.ramp_state
FROM public.voyage_stops s
WHERE s.voyage_id = 1259
ORDER BY s.stop_order;

SELECT rv.id AS reservation_vehicle_id,
       rv.plate_number,
       rv.vehicle_model_id,
       rv.boarding_order,
       rv.alighting_order,
       rv.status,
       rv.checked_in_at,
       rv.loaded_at,
       rv.unloaded_at,
       rv.actual_weight_kg,
       rv.yard_state
FROM public.reservation_vehicles rv
JOIN public.voyages v ON v.id = rv.voyage_id
WHERE v.id = 1259
  AND v.voyage_number = 'S40-DEMO-20261229-PM'
  AND rv.plate_number ~ '^98시29(0[1-9]|[12][0-9]|3[0-4])$'
ORDER BY rv.boarding_order, rv.plate_number;

-- The old fixture must remain untouched. This result is for comparison only.
SELECT v.id, v.voyage_number, v.status,
       (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id = v.id) AS vehicle_count,
       (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id = v.id) AS plan_count,
       (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id = v.id) AS job_count
FROM public.voyages v
WHERE v.voyage_number = 'TEST-V74-MIXED30-20261229';

BEGIN;
SET LOCAL lock_timeout = '5s';

LOCK TABLE public.voyages, public.voyage_stops, public.voyage_segments,
          public.reservations, public.passengers, public.reservation_vehicles,
          public.placement_plans, public.placement_jobs,
          public.vehicle_placements, public.unplaced_vehicles,
          public.vehicle_events, public.passenger_events
IN SHARE ROW EXCLUSIVE MODE;

CREATE TEMP TABLE _pm_reset_voyage ON COMMIT DROP AS
SELECT v.id, v.voyage_number
FROM public.voyages v
WHERE v.id = 1259
  AND v.voyage_number = 'S40-DEMO-20261229-PM';

CREATE TEMP TABLE _pm_reset_vehicles ON COMMIT DROP AS
SELECT rv.id AS reservation_vehicle_id, rv.reservation_id, rv.vehicle_model_id,
       rv.plate_number, rv.boarding_order
FROM public.reservation_vehicles rv
JOIN _pm_reset_voyage v ON v.id = rv.voyage_id
WHERE rv.plate_number ~ '^98시29(0[1-9]|[12][0-9]|3[0-4])$';

CREATE TEMP TABLE _pm_reset_reservations ON COMMIT DROP AS
SELECT DISTINCT r.id AS reservation_id
FROM public.reservations r
JOIN _pm_reset_vehicles rv ON rv.reservation_id = r.id
JOIN _pm_reset_voyage v ON v.id = r.voyage_id;

CREATE TEMP TABLE _pm_reset_plans ON COMMIT DROP AS
SELECT p.id AS placement_plan_id
FROM public.placement_plans p
JOIN _pm_reset_voyage v ON v.id = p.voyage_id;

CREATE TEMP TABLE _pm_reset_jobs ON COMMIT DROP AS
SELECT j.id AS placement_job_id
FROM public.placement_jobs j
JOIN _pm_reset_voyage v ON v.id = j.voyage_id;

DO $guard$
DECLARE
    v_count integer;
    first_stop_count integer;
    stop_count integer;
    vehicle_count integer;
    reservation_count integer;
    first_board_count integer;
    later_board_count integer;
BEGIN
    IF current_database() <> 'rampway' THEN
        RAISE EXCEPTION 'Expected development database rampway; found %', current_database();
    END IF;

    SELECT count(*) INTO v_count FROM _pm_reset_voyage;
    IF v_count <> 1 THEN
        RAISE EXCEPTION 'Target identity mismatch: expected exactly voyage 1259 / S40-DEMO-20261229-PM; found %', v_count;
    END IF;

    SELECT count(*) INTO stop_count FROM public.voyage_stops s
    JOIN _pm_reset_voyage v ON v.id = s.voyage_id;
    SELECT count(*) INTO first_stop_count FROM public.voyage_stops s
    JOIN _pm_reset_voyage v ON v.id = s.voyage_id
    WHERE s.id = 6266 AND s.stop_order = 1;
    IF stop_count <> 5 OR first_stop_count <> 1 THEN
        RAISE EXCEPTION 'Route mismatch: expected 5 stops and stop 6266 at order 1; found stops %, matching first stop %', stop_count, first_stop_count;
    END IF;

    SELECT count(*) INTO vehicle_count FROM _pm_reset_vehicles;
    SELECT count(*) INTO reservation_count FROM _pm_reset_reservations;
    SELECT count(*) INTO first_board_count FROM _pm_reset_vehicles WHERE boarding_order = 1;
    SELECT count(*) INTO later_board_count FROM _pm_reset_vehicles WHERE boarding_order > 1;
    IF vehicle_count <> 34 OR reservation_count <> 34
       OR first_board_count <> 30 OR later_board_count <> 4 THEN
        RAISE EXCEPTION 'Manifest mismatch: expected 34 vehicles/34 reservations (30 first-stop, 4 later); found vehicles %, reservations %, first-stop %, later %',
            vehicle_count, reservation_count, first_board_count, later_board_count;
    END IF;
    IF EXISTS (
        SELECT 1
        FROM generate_series(1, 34) AS n
        WHERE NOT EXISTS (
            SELECT 1 FROM _pm_reset_vehicles rv
            WHERE rv.plate_number = '98시29' || lpad(n::text, 2, '0')
        )
    ) THEN
        RAISE EXCEPTION 'The target plate set is not exactly 98시2901 through 98시2934';
    END IF;

    IF EXISTS (
        SELECT 1 FROM _pm_reset_vehicles rv
        WHERE rv.boarding_order NOT BETWEEN 1 AND 5
           OR rv.vehicle_model_id IS NULL
    ) THEN
        RAISE EXCEPTION 'Vehicle boarding order or model mapping is outside the captured fixture contract';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM _pm_reset_vehicles WHERE vehicle_model_id = 22)
       OR NOT EXISTS (SELECT 1 FROM _pm_reset_vehicles WHERE vehicle_model_id = 23) THEN
        RAISE EXCEPTION 'Expected both vehicle model IDs 22 and 23 in the target manifest';
    END IF;
    IF EXISTS (
        SELECT 1 FROM _pm_reset_vehicles rv
        JOIN public.reservation_vehicles live ON live.id = rv.reservation_vehicle_id
        WHERE live.checked_in_at IS NULL OR live.actual_weight_kg IS NULL
    ) THEN
        RAISE EXCEPTION 'A target vehicle lacks the captured checked-in/measured-weight input; refusing to invent it';
    END IF;

    -- Do not silently leave another reservation on this voyage in a later state.
    IF EXISTS (
        SELECT 1 FROM public.reservations r
        JOIN _pm_reset_voyage v ON v.id = r.voyage_id
        WHERE NOT EXISTS (SELECT 1 FROM _pm_reset_reservations tr WHERE tr.reservation_id = r.id)
    ) THEN
        RAISE EXCEPTION 'Voyage 1259 has a reservation outside the exact 34-vehicle reset set';
    END IF;

    -- Do not erase placement data or events whose voyage/plan references cross scope.
    IF EXISTS (
        SELECT 1 FROM public.vehicle_placements vp
        JOIN _pm_reset_plans p ON p.placement_plan_id = vp.placement_plan_id
        WHERE vp.voyage_id <> 1259
    ) OR EXISTS (
        SELECT 1 FROM public.vehicle_placements vp
        JOIN _pm_reset_voyage v ON v.id = vp.voyage_id
        WHERE NOT EXISTS (SELECT 1 FROM _pm_reset_plans p WHERE p.placement_plan_id = vp.placement_plan_id)
    ) THEN
        RAISE EXCEPTION 'Placement rows cross the target voyage boundary';
    END IF;
    IF EXISTS (
        SELECT 1 FROM public.placement_plans p
        JOIN _pm_reset_plans target ON target.placement_plan_id = p.previous_plan_id
        WHERE p.voyage_id <> 1259
    ) OR EXISTS (
        SELECT 1 FROM public.placement_jobs j
        JOIN _pm_reset_plans target ON target.placement_plan_id = j.previous_plan_id
        WHERE j.voyage_id <> 1259
    ) THEN
        RAISE EXCEPTION 'A plan/job outside voyage 1259 references one of its plans';
    END IF;
    IF EXISTS (
        SELECT 1 FROM public.vehicle_events e
        JOIN _pm_reset_vehicles rv ON rv.reservation_vehicle_id = e.reservation_vehicle_id
        WHERE e.voyage_id <> 1259
    ) OR EXISTS (
        SELECT 1 FROM public.vehicle_events e
        JOIN _pm_reset_plans p ON p.placement_plan_id = e.placement_plan_id
        WHERE e.voyage_id <> 1259
    ) THEN
        RAISE EXCEPTION 'A vehicle event for the target manifest references another voyage';
    END IF;
    IF EXISTS (
        SELECT 1 FROM public.passenger_events e
        JOIN public.passengers p ON p.id = e.passenger_id
        JOIN _pm_reset_reservations r ON r.reservation_id = p.reservation_id
        WHERE e.voyage_id <> 1259
    ) THEN
        RAISE EXCEPTION 'A passenger event for the target reservations references another voyage';
    END IF;

    -- This installed trigger requires an auditable actor/reason for a release
    -- timestamp change. Refuse rather than disable it or fabricate an audit event.
    IF EXISTS (
        SELECT 1 FROM public.voyage_segments s
        JOIN _pm_reset_voyage v ON v.id = s.voyage_id
        WHERE s.whitelist_released_at IS NOT NULL
           OR s.island_resident_released_at IS NOT NULL
    ) THEN
        RAISE EXCEPTION 'A segment protection release exists. The DB audit trigger forbids erasing it; use an approved audit-preserving reset procedure.';
    END IF;
END
$guard$;

-- Remove generated movement/placement records, retaining initial CHECK_IN/WEIGH events.
DELETE FROM public.vehicle_events e
USING _pm_reset_voyage v
WHERE e.voyage_id = v.id
  AND (e.event_type IN ('LOAD', 'UNLOAD', 'TTS_CALL')
       OR EXISTS (SELECT 1 FROM _pm_reset_plans p WHERE p.placement_plan_id = e.placement_plan_id));

DELETE FROM public.passenger_events e
USING _pm_reset_voyage v
WHERE e.voyage_id = v.id;

DELETE FROM public.unplaced_vehicles uv
USING _pm_reset_plans p
WHERE uv.placement_plan_id = p.placement_plan_id;

DELETE FROM public.vehicle_placements vp
USING _pm_reset_plans p
WHERE vp.placement_plan_id = p.placement_plan_id;

-- Break only in-scope self-references so plans/jobs can be deleted in FK order.
UPDATE public.placement_jobs j
SET previous_plan_id = NULL
FROM _pm_reset_jobs target
WHERE j.id = target.placement_job_id;

UPDATE public.placement_plans p
SET previous_plan_id = NULL
FROM _pm_reset_plans target
WHERE p.id = target.placement_plan_id;

DELETE FROM public.placement_plans p
USING _pm_reset_plans target
WHERE p.id = target.placement_plan_id;

DELETE FROM public.placement_jobs j
USING _pm_reset_jobs target
WHERE j.id = target.placement_job_id;

-- Restore state fields only. Keep measured weights and original check-in timestamps.
UPDATE public.passengers p
SET status = 'RESERVED', boarded_at = NULL, alighted_at = NULL
FROM _pm_reset_reservations target
WHERE p.reservation_id = target.reservation_id;

UPDATE public.reservations r
SET status = 'CONFIRMED', cancelled_at = NULL, cancellation_reason = NULL
FROM _pm_reset_reservations target
WHERE r.id = target.reservation_id;

UPDATE public.reservation_vehicles rv
SET status = 'CHECKED_IN',
    loaded_at = NULL,
    unloaded_at = NULL,
    yard_state = 'WAITING',
    yard_space_code = NULL,
    scale_code = NULL,
    actual_position = NULL
FROM _pm_reset_vehicles target
WHERE rv.id = target.reservation_vehicle_id;

UPDATE public.voyage_stops s
SET status = 'SCHEDULED',
    actual_arrival_at = NULL,
    actual_departure_at = NULL,
    ramp_state = 'CLOSED',
    ramp_closed_at = NULL,
    ramp_closed_by = NULL
FROM _pm_reset_voyage v
WHERE s.voyage_id = v.id;

UPDATE public.voyages v
SET status = 'SCHEDULED',
    actual_departure_at = NULL,
    actual_arrival_at = NULL
FROM _pm_reset_voyage target
WHERE v.id = target.id;

-- ADD SQL created segments OPEN with revision default 0 and an empty audit array.
-- Do not update release timestamp columns: the trigger above protects their audit trail.
UPDATE public.voyage_segments s
SET status = 'OPEN',
    placement_input_revision = DEFAULT,
    protection_release_details = DEFAULT
FROM _pm_reset_voyage v
WHERE s.voyage_id = v.id;

COMMIT;

-- Post-reset verification. All first-state counts should match the ADD fixture.
SELECT v.id AS voyage_id,
       v.voyage_number,
       v.status AS voyage_status,
       v.actual_departure_at,
       v.actual_arrival_at,
       (SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id = v.id) AS stop_count,
       (SELECT count(*) FROM public.reservations r WHERE r.voyage_id = v.id) AS reservation_count,
       (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id = v.id) AS vehicle_count,
       (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id = v.id) AS plan_count,
       (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id = v.id) AS job_count,
       (SELECT count(*) FROM public.vehicle_events e WHERE e.voyage_id = v.id
          AND e.event_type IN ('LOAD', 'UNLOAD', 'TTS_CALL')) AS post_seed_vehicle_events,
       (SELECT count(*) FROM public.passenger_events e WHERE e.voyage_id = v.id) AS passenger_events
FROM public.voyages v
WHERE v.id = 1259 AND v.voyage_number = 'S40-DEMO-20261229-PM';

SELECT rv.boarding_order,
       count(*) AS vehicle_count,
       count(*) FILTER (WHERE rv.status = 'CHECKED_IN') AS checked_in_count,
       count(*) FILTER (WHERE rv.loaded_at IS NULL AND rv.unloaded_at IS NULL) AS no_load_unload_timestamps,
       count(*) FILTER (WHERE rv.yard_state = 'WAITING') AS waiting_count,
       count(*) FILTER (WHERE rv.checked_in_at IS NOT NULL AND rv.actual_weight_kg IS NOT NULL) AS retained_checkin_and_weight
FROM public.reservation_vehicles rv
JOIN public.voyages v ON v.id = rv.voyage_id
WHERE v.id = 1259
  AND v.voyage_number = 'S40-DEMO-20261229-PM'
  AND rv.plate_number ~ '^98시29(0[1-9]|[12][0-9]|3[0-4])$'
GROUP BY CASE WHEN rv.boarding_order = 1 THEN 'FIRST_STOP' ELSE 'LATER_STOP' END
ORDER BY CASE WHEN rv.boarding_order = 1 THEN 'FIRST_STOP' ELSE 'LATER_STOP' END;

SELECT r.status AS reservation_status,
       p.status AS passenger_status,
       count(*) AS passenger_rows,
       count(*) FILTER (WHERE p.boarded_at IS NULL AND p.alighted_at IS NULL) AS no_board_alight_timestamps
FROM public.reservations r
JOIN public.voyages v ON v.id = r.voyage_id
JOIN public.passengers p ON p.reservation_id = r.id
WHERE v.id = 1259 AND v.voyage_number = 'S40-DEMO-20261229-PM'
GROUP BY r.status, p.status
ORDER BY r.status, p.status;

SELECT s.id AS stop_id, s.stop_order, s.status, s.actual_arrival_at,
       s.actual_departure_at, s.ramp_state
FROM public.voyage_stops s
WHERE s.voyage_id = 1259
ORDER BY s.stop_order;

SELECT s.id AS segment_id, s.segment_order, s.status,
       s.placement_input_revision, s.whitelist_released_at,
       s.island_resident_released_at, s.protection_release_details
FROM public.voyage_segments s
WHERE s.voyage_id = 1259
ORDER BY s.segment_order;

-- Protected old fixture comparison; this row/count must be unchanged.
SELECT v.id, v.voyage_number, v.status,
       (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id = v.id) AS vehicle_count,
       (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id = v.id) AS plan_count,
       (SELECT count(*) FROM public.placement_jobs j WHERE j.voyage_id = v.id) AS job_count
FROM public.voyages v
WHERE v.voyage_number = 'TEST-V74-MIXED30-20261229';
