-- DEV ONLY. Requires the reference contract documented in README.md in this directory.
-- Creates synthetic equivalents of the four baseline vehicles and twelve added vehicles.
BEGIN;
DO $seed$
DECLARE
    s record;
    rid bigint;
    pid bigint;
    whitelist_id bigint;
    existing bigint;
    num text;
    marker text := 'V74-FIX16';
BEGIN
    IF current_database() <> 'rampway_v74_fixture'
       OR current_setting('rampway.allow_test_seed', true) IS DISTINCT FROM 'on' THEN
        RAISE EXCEPTION 'Use rampway_v74_fixture and explicitly enable rampway.allow_test_seed';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtext(marker));
    IF (SELECT count(*) FROM voyage_stops WHERE voyage_id=1 AND id=stop_order
         AND stop_order BETWEEN 1 AND 5) <> 5
       OR (SELECT count(*) FROM vehicle_models WHERE id IN (1,2,3)) <> 3
       OR (SELECT count(*) FROM fares WHERE id IN (1,2,3,8,13,17)) <> 6 THEN
        RAISE EXCEPTION 'Missing reference contract: voyage 1, stops 1-5, models 1-3, fares 1,2,3,8,13,17';
    END IF;
    FOR s IN
        SELECT * FROM (VALUES
          (1,3,2,8,'TRUCK',8660,2420,2660,5430,5530,'GENERAL'),
          (2,4,3,13,'TRUCK',5135,1740,1970,1705,1805,'GENERAL'),
          (3,5,1,17,'PASSENGER_CAR',5460,1900,1495,1900,2000,'ISLAND_RESIDENT'),
          (4,2,3,3,'TRUCK',5135,1740,1970,1705,1805,'WHITELIST')
        ) AS b(n,stop_id,model_id,fare_id,kind,len,wid,hgt,weight,measured,pool)
        UNION ALL
        SELECT n+4,2,1,2,'PASSENGER_CAR',5460,1900,1495,1900,1900,'GENERAL'
          FROM generate_series(1,12) n
    LOOP
        num := 'TEST-V74-FIX16-' || lpad(s.n::text,3,'0');
        SELECT id INTO existing FROM reservations WHERE reservation_number=num;
        IF FOUND THEN
            IF NOT EXISTS (
                SELECT 1 FROM reservations r JOIN reservation_vehicles v ON v.reservation_id=r.id
                JOIN passengers p ON p.id=v.driver_passenger_id AND p.reservation_id=r.id
                WHERE r.id=existing AND r.change_details->>'testMarker'=marker
                  AND r.voyage_id=1 AND r.boarding_stop_id=1 AND r.alighting_stop_id=s.stop_id
                  AND r.status='CONFIRMED' AND v.status='CHECKED_IN' AND v.checked_in_at IS NOT NULL
                  AND v.vehicle_model_id=s.model_id AND v.fare_id=s.fare_id
                  AND v.length_mm=s.len AND v.width_mm=s.wid AND v.height_mm=s.hgt
                  AND v.weight_kg=s.weight AND v.actual_weight_kg=s.measured
                  AND v.vehicle_type=s.kind AND v.allocated_space_pool=s.pool
                  AND v.plate_number='V74FIX' || lpad(s.n::text,3,'0')
            ) THEN RAISE EXCEPTION 'Conflicting or incomplete fixture %', num; END IF;
            CONTINUE;
        END IF;
        INSERT INTO reservations (
            reservation_number, member_id, booker_type, voyage_id, boarding_stop_id, alighting_stop_id,
            booker_name, booker_phone, booker_email, total_amount, status, confirmed_at,
            boarding_stop_order, alighting_stop_order, booking_channel, change_details, fare_snapshot
        ) VALUES (
            num,NULL,'GUEST',1,1,s.stop_id,'Synthetic fixture ' || s.n,'0100000' || lpad(s.n::text,4,'0'),
            'v74fix' || s.n || '@example.invalid',40000,'CONFIRMED',transaction_timestamp(),
            1,s.stop_id,'ONSITE',jsonb_build_object('testMarker',marker,'sequence',s.n),
            jsonb_build_object('vehicle',jsonb_build_object('fareId',s.fare_id,'vehicleModelId',s.model_id))
        ) RETURNING id INTO rid;
        INSERT INTO passengers (reservation_id,fare_id,name,birth_date,passenger_type,
                                estimated_weight_kg,fare_amount,ticket_number,status,boarding_order,alighting_order)
        VALUES (rid,1,'Synthetic driver ' || s.n,DATE '2000-01-01','ADULT',75,10000,
                'V74FIXP' || lpad(s.n::text,3,'0'),'RESERVED',1,s.stop_id) RETURNING id INTO pid;
        whitelist_id := NULL;
        IF s.pool='WHITELIST' THEN
            INSERT INTO vehicles (member_id,vehicle_model_id,plate_number,vehicle_type,
                length_mm,width_mm,height_mm,curb_weight_kg,whitelist_enabled,whitelist_type,
                whitelist_organization,whitelist_valid_until,expected_loaded_weight_kg,registration_source)
            SELECT NULL,s.model_id,'V74FIX' || lpad(s.n::text,3,'0'),s.kind,s.len,s.wid,s.hgt,s.weight,
                true,'CONTRACT','Synthetic fixture',operation_date,s.measured,'MANUAL'
            FROM voyages WHERE id=1 RETURNING id INTO whitelist_id;
        END IF;
        INSERT INTO reservation_vehicles (
            reservation_id,vehicle_id,driver_passenger_id,fare_id,plate_number,vehicle_type,
            length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,fare_amount,status,spec_source,
            checked_in_at,voyage_id,member_id,booker_type,yard_state,allocated_space_pool,
            vehicle_model_id,boarding_order,alighting_order,whitelist_verified_at,whitelist_vehicle_id
        ) VALUES (
            rid,NULL,pid,s.fare_id,'V74FIX' || lpad(s.n::text,3,'0'),s.kind,
            s.len,s.wid,s.hgt,s.weight,s.measured,30000,'CHECKED_IN','MOCK_API',
            transaction_timestamp(),1,NULL,'GUEST','WAITING',s.pool,s.model_id,1,s.stop_id,
            CASE WHEN s.pool='WHITELIST' THEN transaction_timestamp() ELSE NULL END,whitelist_id
        );
    END LOOP;
END
$seed$;
SELECT count(*) AS fixture_vehicles FROM reservation_vehicles v
JOIN reservations r ON r.id=v.reservation_id
WHERE r.change_details->>'testMarker'='V74-FIX16'
  AND r.reservation_number ~ '^TEST-V74-FIX16-(00[1-9]|01[0-6])$';
COMMIT;
