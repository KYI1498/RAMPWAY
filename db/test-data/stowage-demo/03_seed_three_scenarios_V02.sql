-- Development-only synthetic fixtures. No plans, approvals or boarding events are created.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE voyages IN SHARE ROW EXCLUSIVE MODE;
DO $seed$
DECLARE
  v bigint; s bigint; stops bigint[]; r bigint; driver bigint; w bigint;
  pf bigint; vf bigint; pa numeric; va numeric; m vehicle_models%ROWTYPE;
  scenario integer; n integer; i integer; board integer; dest integer; model bigint;
  kg numeric; pool text; plate text; code text; day date; departure timestamptz;
  ports integer[]; port_count integer;
  policy jsonb := '{"decks":[{"usableVehicleAreaMm2":477240000}],"whitelistPercent":10,"islandResidentPercent":20,"whitelistReservedWeightKg":0,"islandResidentReservedWeightKg":0}';
BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
  IF NOT EXISTS (SELECT 1 FROM vessel_decks WHERE vessel_id=1 AND status='ACTIVE'
    AND length_mm=50200 AND width_mm=12800 AND height_mm=4500
    AND max_weight_kg=175277 AND usable_vehicle_area_mm2=477240000)
  THEN RAISE EXCEPTION 'STERN_40 deck mismatch'; END IF;
  IF EXISTS (SELECT 1 FROM voyages WHERE voyage_number IN
    ('RWDEMO3-COUNT-20280110','RWDEMO3-MIX-20280111','RWDEMO3-PORTS-20280112'))
    OR EXISTS (SELECT 1 FROM vehicles WHERE whitelist_organization = 'RWDEMO3 synthetic')
  THEN RAISE EXCEPTION 'Demo markers already exist'; END IF;
  FOR scenario IN 1..3 LOOP
    day := date '2028-01-09' + scenario;
    departure := (day + time '07:50') AT TIME ZONE 'Asia/Seoul';
    code := CASE scenario WHEN 1 THEN 'RWDEMO3-COUNT-20280110'
      WHEN 2 THEN 'RWDEMO3-MIX-20280111' ELSE 'RWDEMO3-PORTS-20280112' END;
    ports := CASE WHEN scenario=3 THEN ARRAY[1,2,3,4,1] ELSE ARRAY[1,2] END;
    port_count := array_length(ports,1);
    IF EXISTS (SELECT 1 FROM voyages WHERE vessel_id=1 AND status <> 'CANCELLED'
      AND scheduled_departure_at < departure + (port_count-1)*interval '1 hour'
      AND scheduled_arrival_at > departure)
    THEN RAISE EXCEPTION 'Vessel schedule overlaps on %',day; END IF;
    INSERT INTO voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,
      scheduled_arrival_at,status,status_reason,vehicle_space_policy_snapshot,online_booking_closes_at)
    VALUES(1,code,day,departure,departure+(port_count-1)*interval '1 hour',
      'SCHEDULED','Synthetic placement demo '||scenario,policy,
      day::timestamp AT TIME ZONE 'Asia/Seoul') RETURNING id INTO v;
    stops := ARRAY[]::bigint[];
    FOR i IN 1..port_count LOOP
      INSERT INTO voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,
        scheduled_departure_at,boarding_allowed,alighting_allowed,status)
      VALUES(v,ports[i],i,departure+(i-1)*interval '1 hour'-interval '5 minutes',
        CASE WHEN i<port_count THEN departure+(i-1)*interval '1 hour' END,
        i<port_count,i>1,'SCHEDULED') RETURNING id INTO s;
      stops := array_append(stops,s);
    END LOOP;
    FOR i IN 1..port_count-1 LOOP
      INSERT INTO voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status)
      VALUES(v,stops[i],stops[i+1],i,'OPEN');
    END LOOP;
    FOR n IN 1..(CASE scenario WHEN 1 THEN 18 WHEN 2 THEN 10 ELSE 12 END) LOOP
      board := 1; dest := 2; model := 1; kg := 2050; pool := 'GENERAL'; w := NULL;
      IF scenario=2 AND n IN (7,8) THEN model := 3; kg := 2300;
      ELSIF scenario=2 AND n=9 THEN model := 6; kg := 20000;
      ELSIF scenario=2 AND n=10 THEN model := 7; kg := 25000;
      ELSIF scenario=3 THEN
        board := (n-1)%4+1; dest := CASE board WHEN 1 THEN 3 WHEN 2 THEN 4 ELSE 5 END;
        IF n<=4 THEN model := 3; kg := 2300; pool := 'WHITELIST'; END IF;
      END IF;
      -- Demo-only Korean-style plates: passenger 123가, trucks 812가.
      -- The four trailing digits identify the scenario and vehicle (1001..3012).
      plate := (CASE WHEN model IN (3,6,7) THEN '812' ELSE '123' END)
        || '가' || lpad((scenario*1000+n)::text,4,'0');
      IF EXISTS (SELECT 1 FROM vehicles WHERE plate_number=plate)
        OR EXISTS (SELECT 1 FROM reservation_vehicles WHERE plate_number=plate)
      THEN RAISE EXCEPTION 'Demo plate already exists: %',plate; END IF;
      SELECT * INTO STRICT m FROM vehicle_models WHERE id=model;
      IF kg < m.curb_weight_kg OR (m.default_weight_kg IS NOT NULL AND kg > m.default_weight_kg)
        OR m.height_mm > 3000 THEN RAISE EXCEPTION 'Invalid vehicle %',n; END IF;
      SELECT id,amount INTO STRICT pf,pa FROM fares WHERE status='ACTIVE' AND fare_type='PASSENGER'
        AND category='ADULT' AND departure_port_id=ports[board] AND arrival_port_id=ports[dest];
      SELECT id,amount INTO STRICT vf,va FROM fares WHERE status='ACTIVE' AND fare_type='VEHICLE'
        AND category=m.vehicle_type AND departure_port_id=ports[board] AND arrival_port_id=ports[dest];
      IF pool='WHITELIST' THEN
        INSERT INTO vehicles(vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,
          curb_weight_kg,whitelist_enabled,whitelist_type,whitelist_organization,whitelist_valid_until,
          expected_loaded_weight_kg,registration_source)
        VALUES(m.id,plate,m.vehicle_type,m.length_mm,m.width_mm,m.height_mm,m.curb_weight_kg,
          true,'CONTRACT','RWDEMO3 synthetic',date '2028-12-31',kg,'MANUAL') RETURNING id INTO w;
      END IF;
      INSERT INTO reservations(reservation_number,booker_type,voyage_id,boarding_stop_id,
        alighting_stop_id,boarding_stop_order,alighting_stop_order,booker_name,booker_phone,
        booker_email,total_amount,status,confirmed_at,booking_channel,change_details,fare_snapshot)
      VALUES('RWDEMO3-'||scenario||'-'||lpad(n::text,2,'0'),'GUEST',v,stops[board],stops[dest],
        board,dest,'Synthetic demo '||scenario||'-'||n,'00000000000','rwdemo3@example.invalid',
        pa+va,'CONFIRMED',now(),'ONSITE',jsonb_build_object('testMarker','RWDEMO3','scenario',scenario),
        jsonb_build_object('passengers',jsonb_build_array(jsonb_build_object('fareId',pf,'category','ADULT','amount',pa)),
          'vehicle',jsonb_build_object('fareId',vf,'vehicleModelId',m.id,'amount',va),'totalAmount',pa+va))
      RETURNING id INTO r;
      INSERT INTO passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,
        fare_amount,ticket_number,status,boarding_order,alighting_order)
      VALUES(r,pf,'Synthetic driver '||scenario||'-'||n,'1990-01-01','ADULT',75,pa,
        'CDX3P'||scenario||lpad(n::text,2,'0'),'RESERVED',board,dest) RETURNING id INTO driver;
      INSERT INTO reservation_vehicles(reservation_id,voyage_id,booker_type,driver_passenger_id,
        fare_id,plate_number,vehicle_type,vehicle_model_id,length_mm,width_mm,height_mm,weight_kg,
        actual_weight_kg,fare_amount,status,spec_source,checked_in_at,yard_state,allocated_space_pool,
        whitelist_vehicle_id,whitelist_verified_at,boarding_order,alighting_order)
      VALUES(r,v,'GUEST',driver,vf,plate,m.vehicle_type,m.id,m.length_mm,m.width_mm,m.height_mm,kg,
        kg,va,'CHECKED_IN','MOCK_API',now(),'WAITING',pool,w,CASE WHEN w IS NOT NULL THEN now() END,board,dest);
    END LOOP;
    IF (SELECT count(*) FROM reservation_vehicles WHERE voyage_id=v) <>
      (CASE scenario WHEN 1 THEN 18 WHEN 2 THEN 10 ELSE 12 END)
      OR EXISTS (SELECT 1 FROM placement_plans WHERE voyage_id=v)
    THEN RAISE EXCEPTION 'Unexpected fixture state'; END IF;
    FOR i IN 1..port_count-1 LOOP
      IF EXISTS (SELECT 1 FROM reservation_vehicles rv JOIN reservations r ON r.id=rv.reservation_id
        WHERE rv.voyage_id=v AND r.boarding_stop_order<=i AND i<r.alighting_stop_order
        HAVING sum((rv.length_mm::bigint+600)*(rv.width_mm::bigint+600))>477240000*0.7
          OR sum(rv.actual_weight_kg+75)>175277 OR count(*)>50 OR max(rv.height_mm)>3000)
      THEN RAISE EXCEPTION 'Segment capacity exceeded on % segment %',code,i; END IF;
    END LOOP;
    RAISE NOTICE 'Created % voyage_id %',code,v;
  END LOOP;
END $seed$;
COMMIT;
