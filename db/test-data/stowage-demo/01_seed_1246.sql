-- Development fixture reconstructed from RWDEMO1797861630812.
-- Creates a new scheduled voyage; never changes an existing voyage.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL search_path = public, pg_temp;
SET LOCAL lock_timeout = '5s';
LOCK TABLE public.voyages IN SHARE ROW EXCLUSIVE MODE;
DO $seed$
DECLARE
  v bigint; stops bigint[] := ARRAY[]::bigint[]; s bigint; r bigint; driver bigint;
  pf bigint; vf bigint; pa numeric; va numeric; m vehicle_models%ROWTYPE;
  item record; i integer; ports integer[] := ARRAY[1,2,3,4];
  policy jsonb := '{"decks":[{"usableVehicleAreaMm2":477240000}],"whitelistPercent":10,"islandResidentPercent":20,"whitelistReservedWeightKg":0,"islandResidentReservedWeightKg":0}';
BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Wrong database'; END IF;
  IF EXISTS (SELECT 1 FROM voyages WHERE voyage_number='RWDEMO1797861630812')
     OR EXISTS (SELECT 1 FROM reservations WHERE reservation_number IN
       ('RWDEMO1797861630812-A','RWDEMO1797861630812-B','RWDEMO1797861630812-C','RWDEMO1797861630812-D'))
    THEN RAISE EXCEPTION 'Fixture already exists'; END IF;
  IF EXISTS (SELECT 1 FROM voyages WHERE vessel_id=1 AND status <> 'CANCELLED'
      AND scheduled_departure_at < '2026-12-23 14:42+09'
      AND scheduled_arrival_at > '2026-12-23 11:37+09')
    THEN RAISE EXCEPTION 'Vessel schedule overlap'; END IF;
  IF NOT EXISTS (SELECT 1 FROM vessel_decks WHERE vessel_id=1 AND status='ACTIVE'
      AND length_mm=50200 AND width_mm=12800 AND height_mm=4500
      AND max_weight_kg=175277 AND usable_vehicle_area_mm2=477240000)
    THEN RAISE EXCEPTION 'STERN_40 deck mismatch'; END IF;
  INSERT INTO voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,
    scheduled_arrival_at,status,status_reason,vehicle_space_policy_snapshot,online_booking_closes_at)
  VALUES(1,'RWDEMO1797861630812','2026-12-23','2026-12-23 11:37+09',
    '2026-12-23 14:37+09','SCHEDULED','Synthetic multiport demonstration',
    policy,'2026-12-23 00:00+09') RETURNING id INTO v;
  FOR i IN 1..4 LOOP
    INSERT INTO voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,
      scheduled_departure_at,boarding_allowed,alighting_allowed,status)
    VALUES(v,ports[i],i,'2026-12-23 11:32+09'::timestamptz+(i-1)*interval '1 hour',
      '2026-12-23 11:37+09'::timestamptz+(i-1)*interval '1 hour',true,true,'SCHEDULED')
    RETURNING id INTO s;
    stops := array_append(stops,s);
  END LOOP;
  FOR i IN 1..3 LOOP
    INSERT INTO voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status)
    VALUES(v,stops[i],stops[i+1],i,'OPEN');
  END LOOP;
  SELECT * INTO STRICT m FROM vehicle_models WHERE id=1 AND length_mm=5460
    AND width_mm=1900 AND height_mm=1495;
  FOR item IN SELECT * FROM (VALUES ('A',1,3),('B',1,2),('C',2,4),('D',3,4))
       AS seed(suffix,board,exit_stop) LOOP
    SELECT id,amount INTO STRICT pf,pa FROM fares WHERE status='ACTIVE'
      AND fare_type='PASSENGER' AND category='ADULT' AND departure_port_id=ports[item.board]
      AND arrival_port_id=ports[item.exit_stop];
    SELECT id,amount INTO STRICT vf,va FROM fares WHERE status='ACTIVE'
      AND fare_type='VEHICLE' AND category=m.vehicle_type AND departure_port_id=ports[item.board]
      AND arrival_port_id=ports[item.exit_stop];
    INSERT INTO reservations(reservation_number,booker_type,voyage_id,boarding_stop_id,
      alighting_stop_id,boarding_stop_order,alighting_stop_order,booker_name,booker_phone,
      booker_email,total_amount,status,confirmed_at,booking_channel,change_details,fare_snapshot)
    VALUES('RWDEMO1797861630812-'||item.suffix,'GUEST',v,stops[item.board],stops[item.exit_stop],
      item.board,item.exit_stop,'Synthetic demo '||item.suffix,'00000000000',
      'multiport-demo@example.invalid',pa+va,'CONFIRMED',now(),'ONSITE',
      jsonb_build_object('testMarker','CODEX-RWDEMO-1246'),
      jsonb_build_object('passengers',jsonb_build_array(jsonb_build_object('fareId',pf,'category','ADULT','amount',pa)),
        'vehicle',jsonb_build_object('fareId',vf,'vehicleModelId',m.id,'amount',va),'totalAmount',pa+va))
    RETURNING id INTO r;
    INSERT INTO passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,
      fare_amount,ticket_number,status,boarding_order,alighting_order)
    VALUES(r,pf,'Synthetic driver '||item.suffix,'1990-01-01','ADULT',75,pa,
      'CDXMP1246'||item.suffix,'RESERVED',item.board,item.exit_stop) RETURNING id INTO driver;
    INSERT INTO reservation_vehicles(reservation_id,voyage_id,booker_type,driver_passenger_id,
      fare_id,plate_number,vehicle_type,vehicle_model_id,length_mm,width_mm,height_mm,weight_kg,
      actual_weight_kg,fare_amount,status,spec_source,checked_in_at,yard_state,allocated_space_pool,
      boarding_order,alighting_order)
    VALUES(r,v,'GUEST',driver,vf,'CDXMP1246'||item.suffix,m.vehicle_type,m.id,m.length_mm,
      m.width_mm,m.height_mm,1900,1900,va,'CHECKED_IN','MANUAL',now(),'WAITING','GENERAL',
      item.board,item.exit_stop);
  END LOOP;
  IF (SELECT count(*) FROM reservation_vehicles WHERE voyage_id=v) <> 4
    THEN RAISE EXCEPTION 'Unexpected count'; END IF;
  RAISE NOTICE 'Created scheduled synthetic voyage %',v;
END $seed$;
COMMIT;
