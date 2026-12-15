BEGIN;

CREATE OR REPLACE FUNCTION check_whitelist_booking_vehicle() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.whitelist_vehicle_id IS NULL THEN
        IF NEW.allocated_space_pool = 'WHITELIST' THEN
            RAISE EXCEPTION 'Whitelist pool requires a registered vehicle' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM vehicles v JOIN reservations r ON r.id = NEW.reservation_id
        WHERE v.id = NEW.whitelist_vehicle_id AND upper(v.plate_number) = upper(NEW.plate_number)
          AND v.whitelist_enabled AND v.deleted_at IS NULL AND (r.booking_channel = 'ONSITE' OR v.member_id IS NULL OR v.member_id = r.member_id)
          AND v.whitelist_valid_until >= (SELECT operation_date FROM voyages WHERE id = r.voyage_id)
    ) THEN
        RAISE EXCEPTION 'Whitelist vehicle does not match onsite booking' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
-- V6.1 차량 그룹은 모델명과 서버가 관리하는 모델 중량을 기준으로 판정한다.
CREATE FUNCTION booking_vehicle_group(kind TEXT, maximum_weight NUMERIC, model_name TEXT)
RETURNS TEXT LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE
        WHEN model_name ~* '(탱크로리|tank[ -]?(lorry|truck)|tanker)' THEN 'TANKER'
        WHEN model_name ~* '(믹서|레미콘|mixer)' THEN 'MIXER'
        WHEN kind = 'BUS' OR model_name ~* '(펌프|덤프|포크레인|굴착기|트레일러|pump[ -]?truck|dump[ -]?truck|excavator|trailer)'
            OR (kind = 'TRUCK' AND (maximum_weight >= 18000 OR model_name ~* '(^|[^0-9])(18|25)[[:space:]]*(톤|(tons?|t)([^[:alnum:]]|$))'))
            THEN 'LARGE'
        WHEN model_name ~* '(트랙터|tractor)' OR (kind = 'TRUCK' AND (maximum_weight = 5000
            OR model_name ~* '(^|[^0-9])5[[:space:]]*(톤|(tons?|t)([^[:alnum:]]|$))')) THEN 'MEDIUM'
        ELSE 'GENERAL'
    END;
$$;

-- 이미 해당 구간에 실린 그룹별 대수에 신규 차량을 더해 검사한다.
CREATE FUNCTION booking_vehicle_group_limit_reached(
    candidate TEXT, medium_count BIGINT, large_count BIGINT, mixer_count BIGINT, tanker_count BIGINT
) RETURNS BOOLEAN LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE candidate
        WHEN 'MEDIUM' THEN medium_count >= 12
        WHEN 'MIXER' THEN mixer_count >= 4
        WHEN 'LARGE' THEN large_count + tanker_count >= 2
        WHEN 'TANKER' THEN CASE WHEN large_count = 0 THEN tanker_count >= 3
                                ELSE large_count + tanker_count >= 2 END
        ELSE FALSE
    END;
$$;

CREATE FUNCTION enforce_booking_large_vehicle_limit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    route RECORD;
    model RECORD;
    candidate TEXT;
BEGIN
    IF NEW.status IN ('CANCELLED','NO_SHOW','UNLOADED') THEN RETURN NEW; END IF;
    IF TG_OP = 'UPDATE' AND OLD.status NOT IN ('CANCELLED','NO_SHOW','UNLOADED')
        AND OLD.vehicle_type = NEW.vehicle_type AND OLD.weight_kg = NEW.weight_kg
        AND OLD.vehicle_id IS NOT DISTINCT FROM NEW.vehicle_id
        AND OLD.whitelist_vehicle_id IS NOT DISTINCT FROM NEW.whitelist_vehicle_id THEN RETURN NEW; END IF;
    SELECT r.*, v.id as model_id INTO route
    FROM reservations r
    LEFT JOIN vehicles registered ON registered.id = coalesce(NEW.whitelist_vehicle_id,NEW.vehicle_id)
    LEFT JOIN vehicle_models v ON v.id = coalesce(case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
        then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
    WHERE r.id = NEW.reservation_id;
    SELECT max_weight_kg, model_name INTO model FROM vehicle_models WHERE id = route.model_id;
    candidate := booking_vehicle_group(NEW.vehicle_type, coalesce(model.max_weight_kg,NEW.weight_kg),model.model_name);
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
        LEFT JOIN vehicle_models vm ON vm.id = coalesce(case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
            then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
        CROSS JOIN LATERAL (SELECT booking_vehicle_group(rv.vehicle_type,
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
CREATE TRIGGER reservation_vehicle_large_segment_limit
    BEFORE INSERT OR UPDATE OF status, vehicle_type, weight_kg, vehicle_id, whitelist_vehicle_id
    ON reservation_vehicles FOR EACH ROW EXECUTE FUNCTION enforce_booking_large_vehicle_limit();

COMMIT;
