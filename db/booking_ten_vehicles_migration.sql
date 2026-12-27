-- Apply AFTER RAMPWAY_261223_final.sql. Transactional and safe to re-run.
-- Existing future midnight defaults are moved to departure minus one hour.
-- Explicit non-midnight cutoffs are retained. Review this migration before production deployment.
BEGIN;
SET LOCAL lock_timeout = '10s';
-- Compatibility with the integrated main branch's VehicleModel mapping; no display key is inferred.
ALTER TABLE public.vehicle_models ADD COLUMN IF NOT EXISTS visual_model_key varchar(64);
LOCK TABLE public.reservations, public.reservation_vehicles IN SHARE ROW EXCLUSIVE MODE;

-- Recover legacy model identities before switching all policy readers to the vehicle row.
UPDATE public.reservation_vehicles rv SET vehicle_model_id = coalesce(
    CASE WHEN jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
         THEN (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint END,
    (SELECT vehicle_model_id FROM public.vehicles v WHERE v.id = coalesce(rv.whitelist_vehicle_id,rv.vehicle_id)),
    (SELECT vm.id FROM jsonb_array_elements(CASE WHEN jsonb_typeof(r.change_details#>'{onsiteRequest,vehicles}') = 'array'
        THEN r.change_details#>'{onsiteRequest,vehicles}' ELSE '[]'::jsonb END) item
     JOIN public.vehicle_models vm ON vm.id = CASE WHEN jsonb_typeof(item->'vehicleModelId') = 'number'
         THEN (item->>'vehicleModelId')::bigint END
     WHERE upper(regexp_replace(item->>'plateNumber','[[:space:]-]','','g')) = upper(rv.plate_number) LIMIT 1))
FROM public.reservations r WHERE r.id = rv.reservation_id AND rv.vehicle_model_id IS NULL;

DROP INDEX IF EXISTS public.reservation_vehicles_one_per_booking_uq;
CREATE UNIQUE INDEX IF NOT EXISTS reservation_vehicles_booking_plate_uq
    ON public.reservation_vehicles (reservation_id, upper(regexp_replace(plate_number, '[[:space:]-]', '', 'g')));
CREATE UNIQUE INDEX IF NOT EXISTS reservation_vehicles_booking_driver_uq
    ON public.reservation_vehicles (reservation_id, driver_passenger_id);

-- Unknown historic allocations conservatively consume the general pool.
UPDATE public.reservation_vehicles SET allocated_space_pool = 'GENERAL' WHERE allocated_space_pool IS NULL;

CREATE OR REPLACE FUNCTION public.snapshot_booking_vehicle_model() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE model public.vehicle_models%ROWTYPE;
BEGIN
    IF NEW.vehicle_model_id IS NULL THEN
        IF TG_OP = 'INSERT' THEN RAISE EXCEPTION 'A vehicle model is required' USING ERRCODE = '23514'; END IF;
        RETURN NEW;
    END IF;
    IF TG_OP = 'UPDATE' AND NEW.vehicle_model_id IS NOT DISTINCT FROM OLD.vehicle_model_id THEN RETURN NEW; END IF;
    IF TG_OP = 'UPDATE' AND (OLD.status <> 'RESERVED' OR OLD.actual_weight_kg IS NOT NULL) THEN
        RAISE EXCEPTION 'Checked-in vehicle models cannot be replaced' USING ERRCODE = '23514';
    END IF;
    SELECT * INTO STRICT model FROM public.vehicle_models WHERE id = NEW.vehicle_model_id;
    IF model.max_weight_kg IS NULL OR model.max_weight_kg <= 0 THEN
        RAISE EXCEPTION 'Vehicle model maximum weight is required' USING ERRCODE = '23514';
    END IF;
    IF TG_OP = 'INSERT' AND (NEW.vehicle_type,NEW.length_mm,NEW.width_mm,NEW.height_mm,NEW.weight_kg)
        IS DISTINCT FROM (model.vehicle_type,model.length_mm,model.width_mm,model.height_mm,model.max_weight_kg) THEN
        RAISE EXCEPTION 'Vehicle model snapshot changed; retry the booking'
            USING ERRCODE = '23514', CONSTRAINT = 'booking_vehicle_model_snapshot';
    END IF;
    NEW.vehicle_type := model.vehicle_type;
    NEW.length_mm := model.length_mm; NEW.width_mm := model.width_mm; NEW.height_mm := model.height_mm;
    NEW.weight_kg := model.max_weight_kg;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS reservation_vehicle_00_model_snapshot ON public.reservation_vehicles;
CREATE TRIGGER reservation_vehicle_00_model_snapshot BEFORE INSERT OR UPDATE OF vehicle_model_id ON public.reservation_vehicles
FOR EACH ROW EXECUTE FUNCTION public.snapshot_booking_vehicle_model();

-- No fixed per-reservation or vehicle-group count caps. Vessel capacity checks remain in services/engine.
DROP TRIGGER IF EXISTS reservation_vehicle_count_limit ON public.reservation_vehicles;
DROP FUNCTION IF EXISTS public.enforce_booking_vehicle_count();
CREATE OR REPLACE FUNCTION public.booking_vehicle_group_limit_reached(candidate text, medium_count bigint,
    large_count bigint, mixer_count bigint, tanker_count bigint) RETURNS boolean
LANGUAGE sql IMMUTABLE AS $$ SELECT FALSE; $$;

CREATE OR REPLACE FUNCTION public.enforce_booking_large_vehicle_limit() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    route RECORD;
    model RECORD;
    candidate TEXT;
BEGIN
    IF NEW.status IN ('CANCELLED','NO_SHOW','UNLOADED') THEN RETURN NEW; END IF;
    SELECT r.*, v.id as model_id INTO route
    FROM reservations r
    LEFT JOIN vehicles registered ON registered.id = coalesce(NEW.whitelist_vehicle_id,NEW.vehicle_id)
    LEFT JOIN vehicle_models v ON v.id = coalesce(NEW.vehicle_model_id, case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
        then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
    WHERE r.id = NEW.reservation_id;
    IF route.status NOT IN ('PENDING','CONFIRMED','PARTIALLY_CANCELLED') THEN RETURN NEW; END IF;
    SELECT max_weight_kg, model_name, vehicle_type INTO model FROM vehicle_models WHERE id = route.model_id;
    candidate := booking_vehicle_group(coalesce(model.vehicle_type,NEW.vehicle_type), coalesce(model.max_weight_kg,NEW.weight_kg),model.model_name);
    IF candidate = 'GENERAL' THEN RETURN NEW; END IF;
    PERFORM id FROM voyage_segments WHERE voyage_id = route.voyage_id
      AND route.boarding_stop_order <= segment_order AND segment_order < route.alighting_stop_order
      ORDER BY segment_order FOR UPDATE;
    IF EXISTS (
        SELECT 1 FROM voyage_segments s
        JOIN reservations r ON r.voyage_id = s.voyage_id AND r.boarding_stop_order <= s.segment_order
            AND s.segment_order < r.alighting_stop_order
        JOIN reservation_vehicles rv ON rv.reservation_id = r.id AND rv.id <> NEW.id
        LEFT JOIN vehicles registered ON registered.id = coalesce(rv.whitelist_vehicle_id,rv.vehicle_id)
        LEFT JOIN vehicle_models vm ON vm.id = coalesce(rv.vehicle_model_id, case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
            then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
        CROSS JOIN LATERAL (SELECT booking_vehicle_group(coalesce(vm.vehicle_type,rv.vehicle_type),
            coalesce(vm.max_weight_kg,rv.weight_kg),vm.model_name) AS group_code) g
        WHERE s.voyage_id = route.voyage_id AND route.boarding_stop_order <= s.segment_order
          AND s.segment_order < route.alighting_stop_order AND rv.status NOT IN ('CANCELLED','NO_SHOW','UNLOADED')
          AND (r.status IN ('CONFIRMED','PARTIALLY_CANCELLED') OR (r.status = 'PENDING' AND
             (r.expires_at > clock_timestamp() OR EXISTS (SELECT 1 FROM payments p
               WHERE p.reservation_id = coalesce(r.round_trip_root_id,r.id) AND p.status = 'PENDING'
                 AND p.payment_key IS NOT NULL))))
        GROUP BY s.id HAVING booking_vehicle_group_limit_reached(candidate,
            count(*) FILTER (WHERE g.group_code = 'MEDIUM'), count(*) FILTER (WHERE g.group_code = 'LARGE'),
            count(*) FILTER (WHERE g.group_code = 'MIXER'), count(*) FILTER (WHERE g.group_code = 'TANKER'))
    ) THEN RAISE EXCEPTION 'Vehicle group segment limit reached' USING ERRCODE = '23514'; END IF;
    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS reservation_vehicle_large_segment_limit ON public.reservation_vehicles;
CREATE TRIGGER reservation_vehicle_large_segment_limit BEFORE INSERT OR UPDATE OF status, vehicle_type, weight_kg,
    vehicle_id, whitelist_vehicle_id, vehicle_model_id, reservation_id, voyage_id ON public.reservation_vehicles
FOR EACH ROW EXECUTE FUNCTION public.enforce_booking_large_vehicle_limit();

CREATE OR REPLACE FUNCTION public.recheck_booking_vehicle_route() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.voyage_id IS DISTINCT FROM NEW.voyage_id OR OLD.boarding_stop_order IS DISTINCT FROM NEW.boarding_stop_order
       OR OLD.alighting_stop_order IS DISTINCT FROM NEW.alighting_stop_order THEN
        PERFORM id FROM public.voyage_segments WHERE
            (voyage_id = OLD.voyage_id AND segment_order >= OLD.boarding_stop_order AND segment_order < OLD.alighting_stop_order)
            OR (voyage_id = NEW.voyage_id AND segment_order >= NEW.boarding_stop_order AND segment_order < NEW.alighting_stop_order)
            ORDER BY voyage_id, segment_order FOR UPDATE;
        UPDATE public.voyage_segments SET placement_input_revision = placement_input_revision + 1 WHERE
            (voyage_id = OLD.voyage_id AND segment_order >= OLD.boarding_stop_order AND segment_order < OLD.alighting_stop_order)
            OR (voyage_id = NEW.voyage_id AND segment_order >= NEW.boarding_stop_order AND segment_order < NEW.alighting_stop_order);
    END IF;
    UPDATE public.reservation_vehicles SET voyage_id = NEW.voyage_id WHERE reservation_id = NEW.id;
    RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS reservation_vehicle_route_policy ON public.reservations;
CREATE TRIGGER reservation_vehicle_route_policy AFTER UPDATE OF voyage_id, boarding_stop_order, alighting_stop_order,
    status, expires_at ON public.reservations FOR EACH ROW
WHEN (OLD.voyage_id IS DISTINCT FROM NEW.voyage_id OR OLD.boarding_stop_order IS DISTINCT FROM NEW.boarding_stop_order
   OR OLD.alighting_stop_order IS DISTINCT FROM NEW.alighting_stop_order OR OLD.status IS DISTINCT FROM NEW.status
   OR OLD.expires_at IS DISTINCT FROM NEW.expires_at)
EXECUTE FUNCTION public.recheck_booking_vehicle_route();

CREATE OR REPLACE FUNCTION public.set_booking_online_deadline() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.online_booking_closes_at IS NULL THEN
        NEW.online_booking_closes_at := NEW.scheduled_departure_at - interval '1 hour';
    ELSIF TG_OP = 'UPDATE' THEN
        IF NEW.scheduled_departure_at IS DISTINCT FROM OLD.scheduled_departure_at
           AND NEW.online_booking_closes_at IS NOT DISTINCT FROM OLD.online_booking_closes_at
           AND OLD.online_booking_closes_at = OLD.scheduled_departure_at - interval '1 hour' THEN
            NEW.online_booking_closes_at := NEW.scheduled_departure_at - interval '1 hour';
        END IF;
    END IF;
    IF NEW.online_booking_closes_at > NEW.scheduled_departure_at THEN
        RAISE EXCEPTION 'Online booking deadline must not be later than departure' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
UPDATE public.voyages SET online_booking_closes_at = scheduled_departure_at - interval '1 hour'
WHERE actual_departure_at IS NULL AND scheduled_departure_at > clock_timestamp()
  AND (online_booking_closes_at IS NULL OR online_booking_closes_at =
       date_trunc('day', scheduled_departure_at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul');
DROP TRIGGER IF EXISTS reservation_vehicle_change_space_hold ON public.reservation_vehicles;
CREATE TRIGGER reservation_vehicle_change_space_hold BEFORE INSERT OR UPDATE OF status, weight_kg, actual_weight_kg,
    length_mm, width_mm, height_mm, vehicle_type, vehicle_id, vehicle_model_id, plate_number, allocated_space_pool, actual_position
ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.guard_booking_vehicle_change_space();

-- Model-only changes must invalidate previously issued placement verdicts as well.
DROP TRIGGER IF EXISTS reservation_vehicle_placement_revision ON public.reservation_vehicles;
CREATE TRIGGER reservation_vehicle_placement_revision AFTER INSERT OR DELETE OR UPDATE OF status, actual_weight_kg,
    actual_position, allocated_space_pool, length_mm, width_mm, height_mm, weight_kg, vehicle_model_id
ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.bump_booking_placement_revision();
-- All administrator booking APIs reuse ONSITE and created_by. No new tables/channels.
-- Keep the booking scope at INSERT even if an alternate writer bypasses the service.
CREATE OR REPLACE FUNCTION public.guard_admin_booking_scope() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE actor_role text;
BEGIN
    IF NEW.booking_channel <> 'ONSITE' THEN RETURN NEW; END IF;
    SELECT role INTO actor_role FROM public.members WHERE id=NEW.created_by AND status='ACTIVE' AND deleted_at IS NULL;
    IF actor_role IN ('ADMIN','SUPER_ADMIN') THEN RETURN NEW; END IF;
    IF actor_role='FIELD_MANAGER' AND EXISTS (SELECT 1 FROM public.stop_assignments
        WHERE member_id=NEW.created_by AND voyage_stop_id=NEW.boarding_stop_id AND ended_at IS NULL) THEN RETURN NEW; END IF;
    IF actor_role='VESSEL_MANAGER' AND EXISTS (SELECT 1 FROM public.vessel_assignments a
        JOIN public.voyages v ON v.vessel_id=a.vessel_id WHERE a.member_id=NEW.created_by
        AND a.ended_at IS NULL AND v.id=NEW.voyage_id) THEN RETURN NEW; END IF;
    RAISE EXCEPTION 'Administrator booking scope is not assigned' USING ERRCODE='23514';
END;
$$;
DROP TRIGGER IF EXISTS reservation_admin_booking_scope ON public.reservations;
CREATE TRIGGER reservation_admin_booking_scope BEFORE INSERT ON public.reservations
FOR EACH ROW EXECUTE FUNCTION public.guard_admin_booking_scope();
COMMENT ON COLUMN public.reservations.created_by IS 'Administrator who accepted the booking; role snapshot in fare_snapshot.createdByRole';

COMMIT;
