BEGIN;
-- 왕복 차액 대기 중 변경 차량의 기존·목적 구간을 함께 보호한다.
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
            OR (d.draft->>'kind' = 'SCHEDULE_ROUND' AND EXISTS (
                SELECT 1 FROM jsonb_array_elements(d.draft->'moves') leg
                WHERE leg ? 'holdVehicleWeightKg' AND (
                    ((leg->>'sourceVoyageId')::bigint = voyage AND (leg->>'sourceFrom')::int < to_order
                        AND (leg->>'sourceTo')::int > from_order)
                    OR ((leg->>'voyageId')::bigint = voyage AND (leg->>'fromOrder')::int < to_order
                        AND (leg->>'toOrder')::int > from_order)
                )))
          )
          AND d.draft->>'status' = 'PENDING_PAYMENT'
          AND ((d.draft->>'expiresAt')::timestamptz > clock_timestamp() OR EXISTS (
              SELECT 1 FROM payments p WHERE p.reservation_id = r.id
                AND p.idempotency_key = concat('change:',r.id,':',d.draft->>'id')
                AND p.status = 'PENDING' AND p.payment_key IS NOT NULL))
    );
$$;
COMMIT;
