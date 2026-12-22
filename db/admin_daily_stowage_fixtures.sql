-- Manual development data. Apply only with the admin-only voyage API deployed.
-- Each day gets a separate voyage and one unapproved first-stop draft.
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL TIME ZONE 'Asia/Seoul';

CREATE TEMP TABLE daily_vehicle_map (
    old_id bigint PRIMARY KEY, new_id bigint NOT NULL,
    reservation_id bigint NOT NULL, plate text NOT NULL
) ON COMMIT DROP;

DO $daily$
DECLARE
    source_plan public.placement_plans%ROWTYPE;
    source_voyage public.voyages%ROWTYPE;
    d date;
    last_day date := coalesce(nullif(current_setting('rampway.daily_fixture_end', true), '')::date, DATE '2027-12-31');
    shift_days integer;
    number_prefix text;
    src record;
    vid bigint;
    first_stop bigint;
    board_id bigint;
    exit_id bigint;
    booked_id bigint;
    driver_id bigint;
    whitelist_id bigint;
    new_vehicle_id bigint;
    draft_id bigint;
    suffix text;
    vehicle_rows jsonb;
    route_rows jsonb;
    source_policy jsonb;
BEGIN
    IF current_database() <> 'rampway' OR last_day > DATE '2027-12-31' THEN
        RAISE EXCEPTION 'Unexpected database or fixture end date';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtext('TEST-V74-DAILY'));
    SELECT * INTO STRICT source_voyage FROM public.voyages WHERE id=578 AND voyage_number='TEST-V74-16';
    SELECT jsonb_build_object(
        'decks', jsonb_agg(jsonb_build_object('deckId', id,
            'usableVehicleAreaMm2', usable_vehicle_area_mm2) ORDER BY id),
        'whitelistPercent', 10, 'islandResidentPercent', 20,
        'whitelistReservedWeightKg', 0, 'islandResidentReservedWeightKg', 0)
    INTO source_policy
    FROM public.vessel_decks
    WHERE vessel_id=source_voyage.vessel_id AND status='ACTIVE'
    HAVING count(*) > 0 AND bool_and(usable_vehicle_area_mm2 IS NOT NULL AND usable_vehicle_area_mm2 > 0);
    IF source_policy IS NULL THEN
        RAISE EXCEPTION 'Source vessel has no valid active deck capacity';
    END IF;
    SELECT * INTO STRICT source_plan FROM public.placement_plans WHERE id=99 AND voyage_id=578;
    IF (SELECT count(*) FROM public.vehicle_placements WHERE placement_plan_id=99) <> 16
       OR jsonb_array_length(source_plan.input_snapshot->'vehicles') <> 16
       OR (SELECT count(*) FROM public.reservations WHERE voyage_id=578
           AND change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')) <> 30 THEN
        RAISE EXCEPTION 'Source fixture no longer matches the verified template';
    END IF;

    FOR d IN SELECT day::date FROM generate_series(current_date::timestamp, last_day::timestamp, interval '1 day') day
    LOOP
        number_prefix := 'TEST-V74-DAILY-' || to_char(d,'YYYYMMDD');
        IF EXISTS (SELECT 1 FROM public.voyages WHERE voyage_number=number_prefix) THEN
            CONTINUE;
        END IF;
        shift_days := d - source_voyage.operation_date;
        DELETE FROM pg_temp.daily_vehicle_map;
        INSERT INTO public.voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,
            scheduled_arrival_at,online_booking_closes_at,vehicle_space_policy_snapshot,status,status_reason)
        VALUES (source_voyage.vessel_id,number_prefix,d,
            source_voyage.scheduled_departure_at+shift_days*interval '1 day',
            source_voyage.scheduled_arrival_at+shift_days*interval '1 day',
            TIMESTAMPTZ '2000-01-01 00:00:00+09',source_policy,'SCHEDULED','ADMIN_TEST_DAILY')
        RETURNING id INTO vid;

        INSERT INTO public.voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,scheduled_departure_at,
            boarding_allowed,alighting_allowed,reservation_deadline_at,boarding_deadline_at,status)
        SELECT vid,port_id,stop_order,scheduled_arrival_at+shift_days*interval '1 day',
            scheduled_departure_at+shift_days*interval '1 day',boarding_allowed,alighting_allowed,
            TIMESTAMPTZ '2000-01-01 00:00:00+09',boarding_deadline_at+shift_days*interval '1 day','SCHEDULED'
        FROM public.voyage_stops WHERE voyage_id=source_voyage.id ORDER BY stop_order;
        SELECT id INTO STRICT first_stop FROM public.voyage_stops WHERE voyage_id=vid AND stop_order=1;

        INSERT INTO public.voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order)
        SELECT vid,a.id,b.id,src_segment.segment_order FROM public.voyage_segments src_segment
        JOIN public.voyage_stops a ON a.voyage_id=vid AND a.stop_order=src_segment.segment_order
        JOIN public.voyage_stops b ON b.voyage_id=vid AND b.stop_order=src_segment.segment_order+1
        WHERE src_segment.voyage_id=source_voyage.id;

        FOR src IN
            SELECT rv.*,r.boarding_stop_order,r.alighting_stop_order,r.total_amount,r.fare_snapshot,
                p.fare_id AS adult_fare_id,p.fare_amount AS adult_amount,
                row_number() OVER (ORDER BY rv.id) AS sequence
            FROM public.reservation_vehicles rv
            JOIN public.reservations r ON r.id=rv.reservation_id
            JOIN public.passengers p ON p.id=rv.driver_passenger_id
            WHERE r.voyage_id=source_voyage.id AND r.change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')
            ORDER BY rv.id
        LOOP
            suffix := to_char(d,'YYYYMMDD') || lpad(src.sequence::text,2,'0');
            SELECT id INTO STRICT board_id FROM public.voyage_stops WHERE voyage_id=vid AND stop_order=src.boarding_stop_order;
            SELECT id INTO STRICT exit_id FROM public.voyage_stops WHERE voyage_id=vid AND stop_order=src.alighting_stop_order;
            INSERT INTO public.reservations(reservation_number,booker_type,voyage_id,boarding_stop_id,alighting_stop_id,
                booker_name,booker_phone,booker_email,total_amount,status,confirmed_at,
                boarding_stop_order,alighting_stop_order,booking_channel,change_details,fare_snapshot)
            VALUES ('TEST-DAILY-'||suffix,'GUEST',vid,board_id,exit_id,'Synthetic daily driver',
                '01000000000','test-daily-'||suffix||'@example.invalid',src.total_amount,'CONFIRMED',now(),
                src.boarding_stop_order,src.alighting_stop_order,'ONSITE',
                jsonb_build_object('testMarker','V74-ADMIN-DAILY','sequence',src.sequence),src.fare_snapshot)
            RETURNING id INTO booked_id;
            INSERT INTO public.passengers(reservation_id,fare_id,name,birth_date,passenger_type,
                estimated_weight_kg,fare_amount,ticket_number,status,boarding_order,alighting_order)
            VALUES (booked_id,src.adult_fare_id,'Synthetic daily driver',DATE '2000-01-01','ADULT',
                75,src.adult_amount,'V74DP'||suffix,'RESERVED',src.boarding_stop_order,src.alighting_stop_order)
            RETURNING id INTO driver_id;
            whitelist_id := NULL;
            IF src.allocated_space_pool='WHITELIST' THEN
                INSERT INTO public.vehicles(vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,
                    curb_weight_kg,whitelist_enabled,whitelist_type,whitelist_organization,
                    whitelist_valid_until,expected_loaded_weight_kg,registration_source)
                VALUES (src.vehicle_model_id,'V74D'||suffix,src.vehicle_type,src.length_mm,src.width_mm,src.height_mm,
                    src.weight_kg,true,'CONTRACT','Synthetic daily fixture',d,src.actual_weight_kg,'MANUAL')
                RETURNING id INTO whitelist_id;
            END IF;
            INSERT INTO public.reservation_vehicles(reservation_id,driver_passenger_id,fare_id,plate_number,vehicle_type,
                length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,fare_amount,status,spec_source,
                checked_in_at,voyage_id,booker_type,yard_state,allocated_space_pool,
                vehicle_model_id,boarding_order,alighting_order,whitelist_verified_at,whitelist_vehicle_id)
            VALUES (booked_id,driver_id,src.fare_id,'V74D'||suffix,src.vehicle_type,src.length_mm,src.width_mm,src.height_mm,
                src.weight_kg,src.actual_weight_kg,src.fare_amount,'CHECKED_IN','MOCK_API',now(),vid,'GUEST','WAITING',
                src.allocated_space_pool,src.vehicle_model_id,src.boarding_stop_order,src.alighting_stop_order,
                CASE WHEN whitelist_id IS NOT NULL THEN now() END,whitelist_id)
            RETURNING id INTO new_vehicle_id;
            INSERT INTO pg_temp.daily_vehicle_map VALUES (src.id,new_vehicle_id,booked_id,'V74D'||suffix);
        END LOOP;
        IF (SELECT count(*) FROM pg_temp.daily_vehicle_map) <> 30 THEN RAISE EXCEPTION 'Expected 30 test vehicles'; END IF;

        SELECT jsonb_agg(item || jsonb_build_object('id',m.new_id,'reservationId',m.reservation_id,
                   'plateNumber',m.plate,'checkedInAt',now()) ORDER BY entry_ord)
        INTO vehicle_rows
        FROM jsonb_array_elements(source_plan.input_snapshot->'vehicles') WITH ORDINALITY AS e(item,entry_ord)
        JOIN pg_temp.daily_vehicle_map m ON m.old_id=(item->>'id')::bigint;

        SELECT jsonb_agg(item || jsonb_build_object('id',s.id,'voyageId',vid,'status',s.status,'createdAt',s.created_at,
                   'scheduledArrivalAt',s.scheduled_arrival_at,'scheduledDepartureAt',s.scheduled_departure_at,
                   'reservationDeadlineAt',s.reservation_deadline_at,'boardingDeadlineAt',s.boarding_deadline_at) ORDER BY s.stop_order)
        INTO route_rows
        FROM jsonb_array_elements(source_plan.input_snapshot->'route') AS e(item)
        JOIN public.voyage_stops s ON s.voyage_id=vid AND s.stop_order=(item->>'stopOrder')::integer;
        IF jsonb_array_length(vehicle_rows) IS DISTINCT FROM 16 OR jsonb_array_length(route_rows) IS DISTINCT FROM 5 THEN
            RAISE EXCEPTION 'Incomplete draft snapshot remapping';
        END IF;

        INSERT INTO public.placement_plans(voyage_stop_id,version,plan_type,status,total_vehicle_count,
            total_vehicle_weight_kg,utilization_rate,input_snapshot,created_by,voyage_id,vessel_id,revision,
            execution_mode,change_reason)
        VALUES (first_stop,1,'MANUAL','DRAFT',16,source_plan.total_vehicle_weight_kg,source_plan.utilization_rate,
            source_plan.input_snapshot || jsonb_build_object('voyageId',vid,'voyageStopId',first_stop,
                'route',route_rows,'vehicles',vehicle_rows,'fullManifest',vehicle_rows),
            source_plan.created_by,vid,source_voyage.vessel_id,1,'FINAL','Admin test template: draft 99')
        RETURNING id INTO draft_id;

        INSERT INTO public.vehicle_placements(placement_plan_id,reservation_vehicle_id,vessel_deck_id,x_mm,y_mm,
            rotation_deg,length_mm,width_mm,height_mm,weight_kg,loading_order,unloading_order,is_fixed,
            is_manually_modified,voyage_id,vessel_id)
        SELECT draft_id,m.new_id,p.vessel_deck_id,p.x_mm,p.y_mm,p.rotation_deg,p.length_mm,p.width_mm,p.height_mm,
            p.weight_kg,p.loading_order,p.unloading_order,false,false,vid,source_voyage.vessel_id
        FROM public.vehicle_placements p JOIN pg_temp.daily_vehicle_map m ON m.old_id=p.reservation_vehicle_id
        WHERE p.placement_plan_id=99;
        IF (SELECT count(*) FROM public.vehicle_placements WHERE placement_plan_id=draft_id) <> 16 THEN
            RAISE EXCEPTION 'Expected 16 placements in the initial draft';
        END IF;
    END LOOP;
END
$daily$;
COMMIT;
