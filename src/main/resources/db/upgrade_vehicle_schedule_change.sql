BEGIN;
-- 항차 변경에서 예약·차량 복합 외래 키를 함께 갱신할 수 있도록 한다.
DO $$
DECLARE c RECORD;
BEGIN
    FOR c IN SELECT conname FROM pg_constraint
        WHERE conrelid = 'public.reservation_vehicles'::regclass
          AND confrelid = 'public.reservations'::regclass AND contype = 'f'
          AND pg_get_constraintdef(oid) LIKE 'FOREIGN KEY (reservation_id, voyage_id,%'
    LOOP
        EXECUTE format('ALTER TABLE public.reservation_vehicles ALTER CONSTRAINT %I DEFERRABLE INITIALLY IMMEDIATE', c.conname);
    END LOOP;
END;
$$;
CREATE OR REPLACE FUNCTION booking_vehicle_change_in_progress(voyage BIGINT, from_order INTEGER, to_order INTEGER)
RETURNS BOOLEAN LANGUAGE sql VOLATILE AS $$
    SELECT EXISTS (
        SELECT 1 FROM reservations r
        CROSS JOIN LATERAL (SELECT r.change_details->'passengerAdditions'
           ->(r.change_details->>'activePassengerAddition') AS draft) d
        WHERE r.status = 'CONFIRMED' AND (
            (r.voyage_id = voyage AND r.boarding_stop_order < to_order AND r.alighting_stop_order > from_order
              AND (d.draft->>'kind' = 'VEHICLE' OR d.draft ? 'holdVehicleWeightKg'))
            OR (d.draft->>'kind' = 'SCHEDULE' AND d.draft ? 'holdVehicleWeightKg'
                AND (d.draft->'input'->>'voyageId')::bigint = voyage
                AND (d.draft->>'fromOrder')::int < to_order AND (d.draft->>'toOrder')::int > from_order)
          )
          AND d.draft->>'status' = 'PENDING_PAYMENT'
          AND ((d.draft->>'expiresAt')::timestamptz > clock_timestamp() OR EXISTS (
              SELECT 1 FROM payments p WHERE p.reservation_id = r.id
                AND p.idempotency_key = concat('change:',r.id,':',d.draft->>'id')
                AND p.status = 'PENDING' AND p.payment_key IS NOT NULL))
    );
$$;


COMMIT;
