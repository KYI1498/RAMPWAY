\set ON_ERROR_STOP on
-- Development-only synthetic STERN_40 voyage. No placement or operation events.
BEGIN;
SET LOCAL search_path = public, pg_temp;
SET LOCAL lock_timeout = '5s';
LOCK TABLE public.voyages IN SHARE ROW EXCLUSIVE MODE;
DO $seed$
DECLARE
  v bigint; stops bigint[] := ARRAY[]::bigint[]; r bigint; passenger bigint;
  pf bigint; vf bigint; pa numeric; va numeric; m vehicle_models%ROWTYPE;
  item record; i integer; port_ids integer[] := ARRAY[1,2,3,4,1];
  departure timestamptz := '2026-12-24 11:37+09';
  policy jsonb;
BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Wrong database'; END IF;
  IF EXISTS (SELECT 1 FROM voyages WHERE voyage_number='CODEX-STERN40-DEMO-20261224')
    OR EXISTS (SELECT 1 FROM reservations WHERE reservation_number LIKE 'CODEX-S40-20261224-%')
    THEN RAISE EXCEPTION 'Demo marker already exists'; END IF;
  IF EXISTS (SELECT 1 FROM voyages WHERE vessel_id=1
    AND scheduled_departure_at < '2026-12-24 15:37+09'
    AND scheduled_arrival_at > '2026-12-24 11:37+09' AND status <> 'CANCELLED')
    THEN RAISE EXCEPTION 'Vessel schedule overlap'; END IF;
  IF NOT EXISTS (SELECT 1 FROM vessel_decks WHERE vessel_id=1 AND status='ACTIVE'
    AND length_mm=50200 AND width_mm=12800 AND height_mm=4500
    AND max_weight_kg=175277 AND usable_vehicle_area_mm2=477240000)
    THEN RAISE EXCEPTION 'STERN_40 deck mismatch'; END IF;
  policy := '{"decks":[{"usableVehicleAreaMm2":477240000}],"whitelistPercent":10,"islandResidentPercent":20,"whitelistReservedWeightKg":0,"islandResidentReservedWeightKg":0}'::jsonb;
  IF policy IS NULL OR (policy->>'whitelistPercent')::int <> 10
    OR (policy->>'islandResidentPercent')::int <> 20
    OR (policy->>'whitelistReservedWeightKg')::numeric <> 0
    OR (policy->>'islandResidentReservedWeightKg')::numeric <> 0
    THEN RAISE EXCEPTION 'Unexpected capacity policy'; END IF;
  INSERT INTO voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,
    scheduled_arrival_at,status,status_reason,vehicle_space_policy_snapshot,online_booking_closes_at)
  VALUES(1,'CODEX-STERN40-DEMO-20261224','2026-12-24',departure,departure+interval '4 hours',
    'SCHEDULED','Synthetic STERN_40 demonstration only',policy,'2026-12-24 00:00+09') RETURNING id INTO v;
  FOR i IN 1..5 LOOP
    INSERT INTO voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,scheduled_departure_at,
      boarding_allowed,alighting_allowed,status)
    VALUES(v,port_ids[i],i,
      CASE WHEN i=5 THEN departure+interval '4 hours'
        ELSE departure+(i-1)*interval '1 hour'-interval '5 minutes' END,
      CASE WHEN i=5 THEN NULL ELSE departure+(i-1)*interval '1 hour' END,
      i<5,i>1,'SCHEDULED') RETURNING id INTO r;
    stops := array_append(stops,r);
  END LOOP;
  FOR i IN 1..4 LOOP
    INSERT INTO voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status)
    VALUES(v,stops[i],stops[i+1],i,'OPEN');
  END LOOP;
  FOR item IN SELECT * FROM (VALUES
    (1,1,2,1,2050),
    (2,1,2,1,2150),
    (3,1,2,3,2450),
    (4,1,2,1,2000),
    (5,1,3,1,2200),
    (6,1,3,3,2700),
    (7,1,3,2,7600),
    (8,1,3,1,2100),
    (9,1,4,1,1950),
    (10,1,4,1,2050),
    (11,1,4,1,2150),
    (12,1,4,1,2000),
    (13,1,4,3,2300),
    (14,1,4,3,2800),
    (15,1,4,1,2200),
    (16,1,4,2,8200),
    (17,2,3,1,2100),
    (18,2,3,3,2500),
    (19,2,4,1,2150),
    (20,2,4,2,7400),
    (21,3,4,1,2050),
    (22,3,4,3,2600),
    (23,3,5,1,2200),
    (24,3,5,2,7800),
    (25,4,5,1,2000),
    (26,4,5,3,2400),
    (27,4,5,2,8000)
  ) AS seed(n,board,exit,model_id,kg) LOOP
    SELECT * INTO STRICT m FROM vehicle_models WHERE id=item.model_id;
    IF m.height_mm > 3000 OR item.kg <= 0
      OR item.kg < coalesce(m.curb_weight_kg,0)
      OR (m.default_weight_kg IS NOT NULL AND item.kg > greatest(m.default_weight_kg, m.curb_weight_kg,10580))
      THEN RAISE EXCEPTION 'Invalid model or weight %', item.n; END IF;
    SELECT id,amount INTO STRICT pf,pa FROM fares WHERE status='ACTIVE' AND fare_type='PASSENGER'
      AND category='ADULT' AND departure_port_id=port_ids[item.board] AND arrival_port_id=port_ids[item.exit];
    SELECT id,amount INTO STRICT vf,va FROM fares WHERE status='ACTIVE' AND fare_type='VEHICLE'
      AND category=m.vehicle_type AND departure_port_id=port_ids[item.board] AND arrival_port_id=port_ids[item.exit];
    INSERT INTO reservations(reservation_number,booker_type,voyage_id,boarding_stop_id,alighting_stop_id,
      boarding_stop_order,alighting_stop_order,booker_name,booker_phone,booker_email,total_amount,status,
      confirmed_at,booking_channel,change_details,fare_snapshot)
    VALUES('CODEX-S40-20261224-'||lpad(item.n::text,3,'0'),'GUEST',v,stops[item.board],stops[item.exit],
      item.board,item.exit,'Synthetic S40 demo '||item.n,'00000000000','s40-demo@example.invalid',
      pa+va,'CONFIRMED',now(),'ONSITE',jsonb_build_object('testMarker','CODEX-S40-20261224','sequence',item.n),
      jsonb_build_object('passengers',jsonb_build_array(jsonb_build_object('fareId',pf,'category','ADULT','amount',pa)),
        'vehicle',jsonb_build_object('fareId',vf,'vehicleModelId',m.id,'amount',va),'totalAmount',pa+va))
      RETURNING id INTO r;
    INSERT INTO passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,
      fare_amount,ticket_number,status,boarding_order,alighting_order)
    VALUES(r,pf,'Synthetic S40 driver '||item.n,'1990-01-01','ADULT',75,pa,
      'CDS40P24'||lpad(item.n::text,3,'0'),'RESERVED',item.board,item.exit) RETURNING id INTO passenger;
    INSERT INTO reservation_vehicles(reservation_id,voyage_id,booker_type,driver_passenger_id,fare_id,
      plate_number,vehicle_type,vehicle_model_id,length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,
      fare_amount,status,spec_source,checked_in_at,yard_state,allocated_space_pool,boarding_order,alighting_order)
    VALUES(r,v,'GUEST',passenger,vf,'CDS402412'||lpad(item.n::text,3,'0'),m.vehicle_type,m.id,
      m.length_mm,m.width_mm,m.height_mm,item.kg,item.kg,va,'CHECKED_IN','MOCK_API',now(),'WAITING',
      'GENERAL',item.board,item.exit);
  END LOOP;
  IF (SELECT count(*) FROM reservation_vehicles WHERE voyage_id=v) <> 27
     OR (SELECT count(*) FROM placement_plans WHERE voyage_id=v) <> 0
    THEN RAISE EXCEPTION 'Unexpected fixture counts'; END IF;
  FOR i IN 1..4 LOOP
    IF EXISTS (
      SELECT 1 FROM reservation_vehicles rv JOIN reservations b ON b.id=rv.reservation_id
      WHERE rv.voyage_id=v AND b.boarding_stop_order<=i AND i<b.alighting_stop_order
      HAVING sum(rv.length_mm::bigint*rv.width_mm)>477240000*0.7
        OR sum((rv.length_mm::bigint+600)*(rv.width_mm::bigint+600))>477240000*0.7
        OR sum(rv.actual_weight_kg+75)>175277 OR count(*)>50 OR max(rv.height_mm)>3000
    ) THEN RAISE EXCEPTION 'Segment capacity exceeded %',i; END IF;
  END LOOP;
  RAISE NOTICE 'Created synthetic voyage %',v;
END $seed$;

-- Optional: reproduce the later 14-vehicle Incheon candidate set on this new fixture.
\if :{?fit_14}
\else
  \set fit_14 false
\endif
\if :fit_14
DO $fit$
DECLARE changed integer;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM voyages WHERE voyage_number='CODEX-STERN40-DEMO-20261224'
                 AND vessel_id=1 AND status='SCHEDULED')
     OR EXISTS (SELECT 1 FROM placement_plans p JOIN voyages v ON v.id=p.voyage_id
                WHERE v.voyage_number='CODEX-STERN40-DEMO-20261224')
  THEN RAISE EXCEPTION 'Unexpected fixture state'; END IF;
  UPDATE reservation_vehicles rv SET status='CANCELLED',updated_at=now()
  FROM reservations r JOIN voyages v ON v.id=r.voyage_id
  WHERE rv.reservation_id=r.id AND rv.voyage_id=v.id
    AND v.voyage_number='CODEX-STERN40-DEMO-20261224'
    AND r.change_details->>'testMarker'='CODEX-S40-20261224'
    AND r.reservation_number IN ('CODEX-S40-20261224-002','CODEX-S40-20261224-007',
      'CODEX-S40-20261224-019','CODEX-S40-20261224-020','CODEX-S40-20261224-024',
      'CODEX-S40-20261224-027') AND rv.status='CHECKED_IN';
  GET DIAGNOSTICS changed=ROW_COUNT;
  IF changed <> 6 THEN RAISE EXCEPTION 'Unexpected fit count %',changed; END IF;
END $fit$;
\endif
COMMIT;


