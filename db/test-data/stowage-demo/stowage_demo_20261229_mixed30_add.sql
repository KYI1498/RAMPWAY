-- Development-only fixture. Clones only the guarded TEST-V74-16 template.
-- Re-running verifies the existing fixture and creates no duplicate rows.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
SET LOCAL TIME ZONE 'Asia/Seoul';
LOCK TABLE public.vehicle_models, public.voyages, public.voyage_stops,
  public.voyage_segments, public.reservations, public.passengers,
  public.reservation_vehicles, public.vehicles, public.placement_plans,
  public.vehicle_placements IN SHARE ROW EXCLUSIVE MODE;

DO $seed$
DECLARE
  source_voyage public.voyages%ROWTYPE;
  source_plan public.placement_plans%ROWTYPE;
  source_model public.vehicle_models%ROWTYPE;
  src record;
  target_voyage_id bigint;
  first_stop_id bigint;
  target_stop_id bigint;
  target_reservation_id bigint;
  target_passenger_id bigint;
  target_vehicle_id bigint;
  target_model_id bigint;
  small_model_id bigint;
  medium_model_id bigint;
  whitelist_vehicle_id bigint;
  target_plan_id bigint;
  delta_days integer;
  sequence_no integer;
  plate text;
  demo_model_name text;
  model_key text;
  vehicle_rows jsonb;
  route_rows jsonb;
  segment_revisions jsonb;
BEGIN
  IF current_database() <> 'rampway' THEN
    RAISE EXCEPTION 'Expected development database rampway';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema='public' AND table_name='vehicle_models' AND column_name='visual_model_key') THEN
    RAISE EXCEPTION 'Apply the visual_model_key schema migration before this fixture';
  END IF;
  PERFORM pg_advisory_xact_lock(hashtext('stowage_demo_20261229_mixed30'));

  SELECT * INTO STRICT source_voyage FROM public.voyages
    WHERE id=578 AND voyage_number='TEST-V74-16' AND vessel_id=1;
  SELECT * INTO STRICT source_plan FROM public.placement_plans
    WHERE id=99 AND voyage_id=source_voyage.id;
  IF (SELECT count(*) FROM public.reservations
      WHERE voyage_id=source_voyage.id
        AND change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')) <> 30
     OR (SELECT count(*) FROM public.reservation_vehicles WHERE voyage_id=source_voyage.id) <> 30
     OR jsonb_array_length(source_plan.input_snapshot->'vehicles') <> 16
     OR (SELECT count(*) FROM public.vehicle_placements WHERE placement_plan_id=source_plan.id) <> 16 THEN
    RAISE EXCEPTION 'Source template TEST-V74-16 / plan 99 no longer matches the 30/16 fixture contract';
  END IF;

  -- The two visual-only demo models are cloned from exact source model dimensions.
  -- No source model, reservation, passenger, voyage or placement is changed.
  FOREACH demo_model_name IN ARRAY ARRAY['S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM'] LOOP
    IF demo_model_name='S40-DEMO-20261229-SMALL' THEN
      model_key := 'compact_car';
      SELECT vm.* INTO STRICT source_model
      FROM public.reservation_vehicles rv
      JOIN public.reservations r ON r.id=rv.reservation_id
      JOIN public.vehicle_models vm ON vm.id=rv.vehicle_model_id
      WHERE r.voyage_id=source_voyage.id
        AND r.change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')
        AND rv.vehicle_type='PASSENGER_CAR'
        AND (rv.length_mm,rv.width_mm,rv.height_mm)=(3595,1595,1460)
      ORDER BY rv.id LIMIT 1;
    ELSE
      model_key := 'sedan';
      SELECT vm.* INTO STRICT source_model
      FROM public.reservation_vehicles rv
      JOIN public.reservations r ON r.id=rv.reservation_id
      JOIN public.vehicle_models vm ON vm.id=rv.vehicle_model_id
      WHERE r.voyage_id=source_voyage.id
        AND r.change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')
        AND rv.vehicle_type='PASSENGER_CAR'
        AND (rv.length_mm,rv.width_mm,rv.height_mm)=(4845,1835,1455)
      ORDER BY rv.id LIMIT 1;
    END IF;
    IF source_model.vehicle_type<>'PASSENGER_CAR'
       OR (demo_model_name='S40-DEMO-20261229-SMALL'
           AND (source_model.length_mm,source_model.width_mm,source_model.height_mm)<>(3595,1595,1460))
       OR (demo_model_name='S40-DEMO-20261229-MEDIUM'
           AND (source_model.length_mm,source_model.width_mm,source_model.height_mm)<>(4845,1835,1455)) THEN
      RAISE EXCEPTION 'Source model does not match the recorded synthetic vehicle dimensions: %',demo_model_name;
    END IF;

    IF (SELECT count(*) FROM public.vehicle_models WHERE model_name=demo_model_name)>1 THEN
      RAISE EXCEPTION 'Demo model name is not unique: %',demo_model_name;
    END IF;
    SELECT vm.id INTO target_model_id FROM public.vehicle_models vm
      WHERE vm.model_name=demo_model_name FOR UPDATE;
    IF target_model_id IS NULL THEN
      INSERT INTO public.vehicle_models(manufacturer,model_name,model_year,trim_name,vehicle_type,
          length_mm,width_mm,height_mm,curb_weight_kg,max_weight_kg,seat_count,source,
          fare_class_code,default_weight_kg,visual_model_key)
      VALUES('RAMPWAY DEMO',demo_model_name,source_model.model_year,'2026-12-29 MIXED30',
          source_model.vehicle_type,source_model.length_mm,source_model.width_mm,source_model.height_mm,
          source_model.curb_weight_kg,source_model.max_weight_kg,source_model.seat_count,
          'Synthetic visual fixture copied from TEST-V74-16 dimensions',source_model.fare_class_code,
          source_model.default_weight_kg,model_key)
      RETURNING id INTO target_model_id;
    ELSE
      UPDATE public.vehicle_models SET visual_model_key=model_key
        WHERE id=target_model_id AND vehicle_type='PASSENGER_CAR'
          AND (manufacturer='RAMPWAY DEMO' OR model_name=demo_model_name)
          AND length_mm=source_model.length_mm AND width_mm=source_model.width_mm
          AND height_mm=source_model.height_mm
          AND (visual_model_key IS NULL OR visual_model_key=model_key);
      IF NOT FOUND THEN RAISE EXCEPTION 'Demo model conflicts with existing specs/key: %',demo_model_name; END IF;
    END IF;
    IF demo_model_name='S40-DEMO-20261229-SMALL' THEN small_model_id:=target_model_id;
    ELSE medium_model_id:=target_model_id; END IF;
  END LOOP;

  SELECT id INTO target_voyage_id FROM public.voyages
    WHERE vessel_id=source_voyage.vessel_id AND voyage_number='TEST-V74-MIXED30-20261229' FOR UPDATE;
  IF target_voyage_id IS NOT NULL THEN
    IF (SELECT count(*) FROM public.voyage_stops WHERE voyage_id=target_voyage_id) <> 5
       OR (SELECT count(*) FROM public.reservations WHERE voyage_id=target_voyage_id
           AND change_details->>'testMarker'='V74-MIXED30-20261229') <> 30
       OR (SELECT count(*) FROM public.reservation_vehicles WHERE voyage_id=target_voyage_id) <> 30 THEN
      RAISE EXCEPTION 'Existing 20261229 fixture has unexpected contents; refusing to duplicate or repair it';
    END IF;
    IF (SELECT count(*) FROM public.vehicle_models WHERE id=small_model_id
          AND visual_model_key='compact_car') <> 1
       OR (SELECT count(*) FROM public.vehicle_models WHERE id=medium_model_id
          AND visual_model_key='sedan') <> 1 THEN
      RAISE EXCEPTION 'Existing fixture model visual mapping is incomplete';
    END IF;
    RAISE NOTICE 'Fixture already present: voyage_id %, 30 marked reservations/vehicles; no rows were added',target_voyage_id;
    RETURN;
  END IF;

  delta_days := DATE '2026-12-29' - source_voyage.operation_date;
  INSERT INTO public.voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,
      scheduled_arrival_at,online_booking_closes_at,vehicle_space_policy_snapshot,status,status_reason)
  VALUES(source_voyage.vessel_id,'TEST-V74-MIXED30-20261229',DATE '2026-12-29',
      source_voyage.scheduled_departure_at+delta_days*interval '1 day',
      source_voyage.scheduled_arrival_at+delta_days*interval '1 day',
      TIMESTAMPTZ '2000-01-01 00:00:00+09',source_voyage.vehicle_space_policy_snapshot,
      'SCHEDULED','ADMIN_TEST_MIXED30_20261229') RETURNING id INTO target_voyage_id;

  FOR src IN SELECT * FROM public.voyage_stops WHERE voyage_id=source_voyage.id ORDER BY stop_order LOOP
    INSERT INTO public.voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,
        scheduled_departure_at,boarding_allowed,alighting_allowed,reservation_deadline_at,
        boarding_deadline_at,status)
    VALUES(target_voyage_id,src.port_id,src.stop_order,
        src.scheduled_arrival_at+delta_days*interval '1 day',
        src.scheduled_departure_at+delta_days*interval '1 day',src.boarding_allowed,
        src.alighting_allowed,TIMESTAMPTZ '2000-01-01 00:00:00+09',
        src.boarding_deadline_at+delta_days*interval '1 day','SCHEDULED')
    RETURNING id INTO target_stop_id;
  END LOOP;
  SELECT id INTO STRICT first_stop_id FROM public.voyage_stops
    WHERE voyage_id=target_voyage_id AND stop_order=1;
  INSERT INTO public.voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order)
  SELECT target_voyage_id,a.id,b.id,sg.segment_order
  FROM public.voyage_segments sg
  JOIN public.voyage_stops a ON a.voyage_id=target_voyage_id AND a.stop_order=sg.segment_order
  JOIN public.voyage_stops b ON b.voyage_id=target_voyage_id AND b.stop_order=sg.segment_order+1
  WHERE sg.voyage_id=source_voyage.id;
  SELECT coalesce(jsonb_agg(jsonb_build_object('segmentId',id,'revision',placement_input_revision)
      ORDER BY segment_order),'[]'::jsonb)
  INTO segment_revisions FROM public.voyage_segments WHERE voyage_id=target_voyage_id;

  CREATE TEMP TABLE demo_vehicle_map(old_id bigint PRIMARY KEY,new_id bigint NOT NULL,
      reservation_id bigint NOT NULL,plate text NOT NULL,model_id bigint NOT NULL) ON COMMIT DROP;
  sequence_no:=0;
  FOR src IN
    SELECT rv.*,r.boarding_stop_order,r.alighting_stop_order,r.total_amount,r.fare_snapshot,
      p.fare_id AS adult_fare_id,p.fare_amount AS adult_amount
    FROM public.reservation_vehicles rv
    JOIN public.reservations r ON r.id=rv.reservation_id
    JOIN public.passengers p ON p.id=rv.driver_passenger_id
    WHERE r.voyage_id=source_voyage.id
      AND r.change_details->>'testMarker' IN ('V74-RW16','V74-RW16-ISLAND')
    ORDER BY rv.id
  LOOP
    sequence_no:=sequence_no+1;
    plate:='CDX20261229'||lpad(sequence_no::text,2,'0');
    target_model_id:=CASE
      WHEN (src.length_mm,src.width_mm,src.height_mm)=(3595,1595,1460) THEN small_model_id
      WHEN (src.length_mm,src.width_mm,src.height_mm)=(4845,1835,1455) THEN medium_model_id
      ELSE src.vehicle_model_id END;
    SELECT id INTO STRICT target_stop_id FROM public.voyage_stops
      WHERE voyage_id=target_voyage_id AND stop_order=src.boarding_stop_order;
    INSERT INTO public.reservations(reservation_number,booker_type,voyage_id,boarding_stop_id,
        alighting_stop_id,booker_name,booker_phone,booker_email,total_amount,status,confirmed_at,
        boarding_stop_order,alighting_stop_order,booking_channel,change_details,fare_snapshot)
    VALUES('TEST-MIXED30-20261229-'||lpad(sequence_no::text,2,'0'),'GUEST',target_voyage_id,
        target_stop_id,(SELECT id FROM public.voyage_stops WHERE voyage_id=target_voyage_id
          AND stop_order=src.alighting_stop_order),'Synthetic mixed30 driver','01000000000',
        'mixed30-'||lpad(sequence_no::text,2,'0')||'@example.invalid',src.total_amount,'CONFIRMED',now(),
        src.boarding_stop_order,src.alighting_stop_order,'ONSITE',
        jsonb_build_object('testMarker','V74-MIXED30-20261229','sourceTemplateReservationId',src.reservation_id,
          'sequence',sequence_no),
        jsonb_set(src.fare_snapshot,'{vehicle,vehicleModelId}',to_jsonb(target_model_id),true))
    RETURNING id INTO target_reservation_id;
    INSERT INTO public.passengers(reservation_id,fare_id,name,birth_date,passenger_type,
        estimated_weight_kg,fare_amount,ticket_number,status,boarding_order,alighting_order)
    VALUES(target_reservation_id,src.adult_fare_id,'Synthetic mixed30 driver',DATE '2000-01-01','ADULT',
        75,src.adult_amount,'MIX30P20261229'||lpad(sequence_no::text,2,'0'),'RESERVED',
        src.boarding_stop_order,src.alighting_stop_order) RETURNING id INTO target_passenger_id;
    whitelist_vehicle_id:=NULL;
    IF src.allocated_space_pool='WHITELIST' THEN
      INSERT INTO public.vehicles(vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,
          curb_weight_kg,whitelist_enabled,whitelist_type,whitelist_organization,whitelist_valid_until,
          expected_loaded_weight_kg,registration_source)
      SELECT src.vehicle_model_id,plate,src.vehicle_type,src.length_mm,src.width_mm,src.height_mm,
          vm.curb_weight_kg,true,'CONTRACT','V74 MIXED30 20261229',DATE '2026-12-29',
          src.actual_weight_kg,'MANUAL'
      FROM public.vehicle_models vm WHERE vm.id=src.vehicle_model_id
      RETURNING id INTO whitelist_vehicle_id;
    END IF;
    INSERT INTO public.reservation_vehicles(reservation_id,driver_passenger_id,fare_id,plate_number,
        vehicle_type,vehicle_model_id,length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,
        fare_amount,status,spec_source,checked_in_at,voyage_id,booker_type,yard_state,
        allocated_space_pool,whitelist_vehicle_id,whitelist_verified_at,boarding_order,alighting_order)
    VALUES(target_reservation_id,target_passenger_id,src.fare_id,plate,src.vehicle_type,target_model_id,
        src.length_mm,src.width_mm,src.height_mm,src.weight_kg,src.actual_weight_kg,src.fare_amount,
        'CHECKED_IN','MOCK_API',now(),target_voyage_id,'GUEST','WAITING',src.allocated_space_pool,
        whitelist_vehicle_id,CASE WHEN whitelist_vehicle_id IS NULL THEN NULL ELSE now() END,
        src.boarding_stop_order,src.alighting_stop_order) RETURNING id INTO target_vehicle_id;
    INSERT INTO demo_vehicle_map VALUES(src.id,target_vehicle_id,target_reservation_id,plate,target_model_id);
  END LOOP;
  IF sequence_no<>30 THEN RAISE EXCEPTION 'Expected 30 cloned reservation vehicles, got %',sequence_no; END IF;

  SELECT jsonb_agg(item || jsonb_build_object('id',m.new_id,'reservationId',m.reservation_id,
      'plateNumber',m.plate,'vehicleModelId',m.model_id,'checkedInAt',now()) ORDER BY entry_ord)
  INTO vehicle_rows
  FROM jsonb_array_elements(source_plan.input_snapshot->'vehicles') WITH ORDINALITY AS e(item,entry_ord)
  JOIN demo_vehicle_map m ON m.old_id=(item->>'id')::bigint;
  SELECT jsonb_agg(item || jsonb_build_object('id',s.id,'voyageId',target_voyage_id,
      'status',s.status,'createdAt',s.created_at,'scheduledArrivalAt',s.scheduled_arrival_at,
      'scheduledDepartureAt',s.scheduled_departure_at,'reservationDeadlineAt',s.reservation_deadline_at,
      'boardingDeadlineAt',s.boarding_deadline_at) ORDER BY s.stop_order)
  INTO route_rows
  FROM jsonb_array_elements(source_plan.input_snapshot->'route') AS e(item)
  JOIN public.voyage_stops s ON s.voyage_id=target_voyage_id
    AND s.stop_order=(item->>'stopOrder')::integer;
  IF jsonb_array_length(vehicle_rows)<>16 OR jsonb_array_length(route_rows)<>5 THEN
    RAISE EXCEPTION 'Could not remap the 16-vehicle plan snapshot and five-stop route';
  END IF;

  INSERT INTO public.placement_plans(voyage_stop_id,version,plan_type,status,total_vehicle_count,
      total_vehicle_weight_kg,utilization_rate,input_snapshot,created_by,voyage_id,vessel_id,
      revision,execution_mode,change_reason)
  SELECT first_stop_id,1,source_plan.plan_type,'DRAFT',16,source_plan.total_vehicle_weight_kg,
      source_plan.utilization_rate,
      source_plan.input_snapshot || jsonb_build_object('voyageId',target_voyage_id,
        'voyageStopId',first_stop_id,'route',route_rows,'vehicles',vehicle_rows,
        'fullManifest',vehicle_rows,'segmentRevisions',segment_revisions),
      source_plan.created_by,target_voyage_id,source_voyage.vessel_id,1,source_plan.execution_mode,
      'Initial synthetic mixed30 fixture copied from TEST-V74-16 plan 99'
  FROM public.voyage_stops WHERE id=first_stop_id
  RETURNING id INTO target_plan_id;
  INSERT INTO public.vehicle_placements(placement_plan_id,reservation_vehicle_id,vessel_deck_id,x_mm,y_mm,
      rotation_deg,length_mm,width_mm,height_mm,weight_kg,loading_order,unloading_order,is_fixed,
      is_manually_modified,voyage_id,vessel_id)
  SELECT target_plan_id,m.new_id,p.vessel_deck_id,p.x_mm,p.y_mm,p.rotation_deg,p.length_mm,p.width_mm,
      p.height_mm,p.weight_kg,p.loading_order,p.unloading_order,false,false,target_voyage_id,p.vessel_id
  FROM public.vehicle_placements p
  JOIN demo_vehicle_map m ON m.old_id=p.reservation_vehicle_id
  WHERE p.placement_plan_id=source_plan.id;
  IF (SELECT count(*) FROM public.vehicle_placements WHERE placement_plan_id=target_plan_id)<>16 THEN
    RAISE EXCEPTION 'Expected 16 initial placements';
  END IF;

    RAISE NOTICE 'Created TEST-V74-MIXED30-20261229 voyage %, 5 stops, 30 reservations/vehicles, 30 passengers, DRAFT plan % with 16 placements',
      target_voyage_id,target_plan_id;
END $seed$;
COMMIT;

-- Post-insert verification; this result is read-only.
SELECT v.id AS voyage_id,v.voyage_number,v.status,
  (SELECT count(*) FROM public.voyage_stops s WHERE s.voyage_id=v.id) AS stops,
  (SELECT count(*) FROM public.reservations r WHERE r.voyage_id=v.id
    AND r.change_details->>'testMarker'='V74-MIXED30-20261229') AS reservations,
  (SELECT count(*) FROM public.passengers p JOIN public.reservations r ON r.id=p.reservation_id
    WHERE r.voyage_id=v.id AND r.change_details->>'testMarker'='V74-MIXED30-20261229') AS passengers,
  (SELECT count(*) FROM public.reservation_vehicles rv WHERE rv.voyage_id=v.id) AS vehicles,
  (SELECT count(*) FROM public.placement_plans p WHERE p.voyage_id=v.id AND p.status='DRAFT') AS draft_plans
FROM public.voyages v WHERE v.voyage_number='TEST-V74-MIXED30-20261229';
SELECT model_name,length_mm,width_mm,height_mm,visual_model_key
FROM public.vehicle_models
WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM') ORDER BY model_name;
SELECT rv.id AS reservation_vehicle_id,rv.vehicle_model_id,vm.model_name,vm.visual_model_key,
  rv.length_mm,rv.width_mm,rv.height_mm,rv.status
FROM public.reservation_vehicles rv
JOIN public.voyages v ON v.id=rv.voyage_id
LEFT JOIN public.vehicle_models vm ON vm.id=rv.vehicle_model_id
WHERE v.voyage_number='TEST-V74-MIXED30-20261229' ORDER BY rv.id;
