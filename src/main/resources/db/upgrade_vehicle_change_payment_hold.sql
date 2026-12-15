BEGIN;
-- 증액 차량 교체의 원본 차량과 후보 차량 양쪽을 보호하는 동안 구간 차량 추가를 보류한다.
CREATE FUNCTION booking_vehicle_change_in_progress(voyage BIGINT, from_order INTEGER, to_order INTEGER)
RETURNS BOOLEAN LANGUAGE sql VOLATILE AS $$
    SELECT EXISTS (
        SELECT 1 FROM reservations r
        CROSS JOIN LATERAL (SELECT r.change_details->'passengerAdditions'
           ->(r.change_details->>'activePassengerAddition') AS draft) d
        WHERE r.voyage_id = voyage AND r.boarding_stop_order < to_order AND r.alighting_stop_order > from_order
          AND r.status = 'CONFIRMED' AND d.draft->>'kind' = 'VEHICLE'
          AND d.draft->>'status' = 'PENDING_PAYMENT'
          AND ((d.draft->>'expiresAt')::timestamptz > clock_timestamp() OR EXISTS (
              SELECT 1 FROM payments p WHERE p.reservation_id = r.id
                AND p.idempotency_key = concat('change:',r.id,':',d.draft->>'id')
                AND p.status = 'PENDING' AND p.payment_key IS NOT NULL))
    );
$$;

-- 현장 시스템도 공통 DB의 같은 구간 잠금과 검사에 걸리게 한다.
CREATE FUNCTION guard_booking_vehicle_change_space() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    route RECORD;
BEGIN
    IF NEW.status IN ('CANCELLED','NO_SHOW','UNLOADED') THEN RETURN NEW; END IF;
    SELECT voyage_id, boarding_stop_order, alighting_stop_order INTO route
    FROM reservations WHERE id = NEW.reservation_id;
    PERFORM id FROM voyage_segments
    WHERE voyage_id = route.voyage_id AND segment_order >= route.boarding_stop_order
       AND segment_order < route.alighting_stop_order ORDER BY segment_order FOR UPDATE;
    IF booking_vehicle_change_in_progress(route.voyage_id, route.boarding_stop_order, route.alighting_stop_order)
        THEN RAISE EXCEPTION 'Vehicle replacement payment is pending'
            USING ERRCODE = '23514', CONSTRAINT = 'booking_vehicle_change_space_hold'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER reservation_vehicle_change_space_hold
    BEFORE INSERT OR UPDATE OF status, weight_kg, actual_weight_kg, length_mm, width_mm, height_mm,
        vehicle_type, vehicle_id, plate_number, allocated_space_pool, actual_position
    ON reservation_vehicles FOR EACH ROW EXECUTE FUNCTION guard_booking_vehicle_change_space();
COMMIT;
