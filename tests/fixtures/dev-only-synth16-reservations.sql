-- DEV TEST ONLY. Never run against production or as application initialization.
-- Requires a separately prepared rampway_v74_fixture database with test voyage 1,
-- stops 1/2, fare IDs 1/2 and vehicle model 1 matching the fixture contract.
-- The seed uses fixed reference IDs and synthetic contact values.
BEGIN;
DO $guard$
BEGIN
    IF current_database() <> 'rampway_v74_fixture' THEN
        RAISE EXCEPTION 'This seed only runs in rampway_v74_fixture';
    END IF;
    IF current_setting('rampway.allow_test_seed', true) IS DISTINCT FROM 'on' THEN
        RAISE EXCEPTION 'Explicit session opt-in required';
    END IF;
END
$guard$;
-- One-statement, atomic, idempotent seed for 12 synthetic first-stop boarders.
-- This targets the development dummy DB `rampway` only. It does not change plan 97.
-- Re-running adds only reservation numbers that are not already present.
WITH requested AS (
    SELECT n
    FROM generate_series(1, 12) AS n
), new_reservations AS (
    INSERT INTO public.reservations (
        reservation_number, member_id, booker_type, voyage_id,
        boarding_stop_id, alighting_stop_id, booker_name, booker_phone,
        booker_email, total_amount, status, confirmed_at,
        boarding_stop_order, alighting_stop_order, booking_channel,
        created_by, change_details, fare_snapshot
    )
    SELECT
        'TEST-V74-SYNTH16-' || lpad(r.n::text, 3, '0'),
        NULL, 'GUEST', 1, 1, 2,
        'V74 합성 예약자 ' || lpad(r.n::text, 3, '0'),
        '0100000' || lpad(r.n::text, 4, '0'),
        'v74-synth-' || lpad(r.n::text, 3, '0') || '@example.invalid',
        40000, 'CONFIRMED', transaction_timestamp(),
        1, 2, 'ONSITE', NULL,
        jsonb_build_object('testMarker', 'V74-SYNTH16', 'sequence', r.n),
        jsonb_build_object(
            'passengers', jsonb_build_array(
                jsonb_build_object('fareId', 1, 'category', 'ADULT', 'amount', 10000)
            ),
            'vehicle', jsonb_build_object('fareId', 2, 'vehicleModelId', 1, 'amount', 30000),
            'totalAmount', 40000
        )
    FROM requested r
    WHERE NOT EXISTS (
        SELECT 1 FROM public.reservations existing
        WHERE existing.reservation_number = 'TEST-V74-SYNTH16-' || lpad(r.n::text, 3, '0')
    )
    RETURNING id, reservation_number
), new_passengers AS (
    INSERT INTO public.passengers (
        reservation_id, fare_id, name, birth_date, passenger_type,
        estimated_weight_kg, fare_amount, ticket_number, status,
        boarding_order, alighting_order
    )
    SELECT
        r.id, 1,
        'V74 합성 탑승자 ' || right(r.reservation_number, 3),
        DATE '2000-01-01', 'ADULT', 75.000, 10000,
        'V74SYN16P' || right(r.reservation_number, 3), 'RESERVED', 1, 2
    FROM new_reservations r
    RETURNING id, reservation_id
), new_vehicles AS (
    INSERT INTO public.reservation_vehicles (
        reservation_id, vehicle_id, driver_passenger_id, fare_id, plate_number,
        vehicle_type, length_mm, width_mm, height_mm, weight_kg, actual_weight_kg,
        fare_amount, status, spec_source, checked_in_at, voyage_id, member_id,
        booker_type, yard_state, allocated_space_pool, vehicle_model_id,
        boarding_order, alighting_order
    )
    SELECT
        p.reservation_id, NULL, p.id, 2,
        'V74SYN' || right(r.reservation_number, 3),
        'PASSENGER_CAR', 5460, 1900, 1495, 1900.000, 1900.000,
        30000, 'CHECKED_IN', 'MOCK_API', transaction_timestamp(), 1, NULL,
        'GUEST', 'WAITING', 'GENERAL', 1, 1, 2
    FROM new_passengers p
    JOIN new_reservations r ON r.id = p.reservation_id
    RETURNING id, reservation_id, driver_passenger_id
)
SELECT
    r.reservation_number,
    r.id AS reservation_id,
    v.id AS reservation_vehicle_id,
    v.driver_passenger_id AS passenger_id
FROM new_vehicles v
JOIN new_reservations r ON r.id = v.reservation_id
ORDER BY r.reservation_number;

COMMIT;
