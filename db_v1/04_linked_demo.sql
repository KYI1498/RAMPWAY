-- Development only. 121 daily synthetic voyages, 2026-12-01 through 2027-03-31.
-- Dedicated ports, vessel, accounts, model and fares keep existing fixtures separate.
-- Plans and operational history are synthetic. No physical ramp proof is asserted.
BEGIN;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'Asia/Seoul';
SET LOCAL lock_timeout = '5s';
DO $seed$
DECLARE
  tag constant text := 'RWX123';
  day date; dep timestamptz; mid_arr timestamptz; mid_dep timestamptz; fin timestamptz;
  admin_id bigint; manager_id bigint; field_id bigint; users bigint[] := '{}';
  ports bigint[] := '{}'; model bigint; vessel bigint; deck bigint;
  pf bigint; vf bigint; pa bigint; va bigint; v bigint; stops bigint[];
  r bigint; pax bigint; rv bigint; pay bigint; log_id bigint; job bigint; plan1 bigint; plan2 bigint;
  rv_ids bigint[]; pax_ids bigint[]; log_ids bigint[]; member_ref bigint; vehicle_ref bigint;
  master_vehicles bigint[] := '{}'; board integer; dest integer; mode integer;
  j integer; k integer; a integer; b integer; amount bigint; kg numeric; plate text;
  code text; res_state text; pax_state text; vehicle_state text;
  board_at timestamptz; alight_at timestamptz; check_at timestamptz; load_at timestamptz;
  positions_x integer[] := ARRAY[1000,4000,7000,1000,4000,1000];
  positions_y integer[] := ARRAY[6000,6000,6000,13000,13000,6000];
  layout jsonb := '{"profile":"STERN_40","virtual_deck":true,"boundary":[[-6400,0],[6400,0],[6400,50200],[-6400,50200]],"obstacles":[],"lanes":[],"ramps":[],"ramp_visual_status":"VISUAL_ONLY_NO_PHYSICAL_GEOMETRY","demo_ramp_assumption":{"width_mm":4600,"length_mm":5800,"physical_verified":false}}';
  policy jsonb := '{"decks":[{"usableVehicleAreaMm2":477240000}],"whitelistPercent":10,"islandResidentPercent":20,"whitelistReservedWeightKg":0,"islandResidentReservedWeightKg":0}';
  snap jsonb;
BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
  LOCK TABLE voyages, members, ports, vessels, vehicle_models, vehicles, fares IN SHARE ROW EXCLUSIVE MODE;
  -- A completed prior run is safe to skip. Partial or edited fixtures require review.
  IF EXISTS (SELECT 1 FROM voyages WHERE status_reason='RWX123' OR voyage_number LIKE 'RWX123-%') THEN
    IF (SELECT count(*) FROM voyages WHERE status_reason='RWX123'
          AND operation_date BETWEEN date '2026-12-01' AND date '2027-03-31'
          AND voyage_number='RWX123-'||to_char(operation_date,'YYYYMMDD')) = 121
       AND (SELECT count(DISTINCT operation_date) FROM voyages WHERE status_reason='RWX123') = 121
       AND (SELECT count(*) FROM reservations r JOIN voyages v ON v.id=r.voyage_id
            WHERE v.status_reason='RWX123' AND r.reservation_number IN
              (SELECT v.voyage_number||'-R'||n FROM generate_series(1,7) n)) = 847
       AND (SELECT count(*) FROM placement_plans p JOIN voyages v ON v.id=p.voyage_id
            WHERE v.status_reason='RWX123' AND p.algorithm_version='SYNTHETIC-DEMO') = 201
       AND (SELECT count(*) FROM placement_jobs p JOIN voyages v ON v.id=p.voyage_id
            WHERE v.status_reason='RWX123' AND p.rules_version='SYNTHETIC-DEMO'
              AND p.request_key IN (v.voyage_number||'-J1',v.voyage_number||'-J2')) = 201
       AND EXISTS (SELECT 1 FROM vessels WHERE vessel_code='RWX123-S40') THEN
      RAISE NOTICE 'RWX123 linked demo already present; skipping';
      RETURN;
    END IF;
    RAISE EXCEPTION 'RWX123 data is partial or changed; inspect before adding';
  END IF;
  IF EXISTS (SELECT 1 FROM members WHERE login_id LIKE 'rwx123_%')
    OR EXISTS (SELECT 1 FROM ports WHERE port_code IN ('RWX-IC','RWX-JW','RWX-SB'))
    OR EXISTS (SELECT 1 FROM vessels WHERE vessel_code='RWX123-S40')
    OR EXISTS (SELECT 1 FROM vehicle_models WHERE model_name='RWX123-PASSENGER')
    OR EXISTS (SELECT 1 FROM voyages WHERE voyage_number LIKE 'RWX123-%')
    OR EXISTS (SELECT 1 FROM reservations WHERE reservation_number LIKE 'RWX123-%')
    OR EXISTS (SELECT 1 FROM vehicles WHERE plate_number IN ('99가9101','99가9103','99가9105'))
  THEN RAISE EXCEPTION 'RWX123 markers already exist; inspect before rerunning'; END IF;

  INSERT INTO members(login_id,password_hash,name,email,phone_number,role,status)
  VALUES ('rwx123_admin','!disabled-demo-login','RWX123 Admin','rwx123-admin@example.invalid','01000009100','ADMIN','ACTIVE') RETURNING id INTO admin_id;
  -- Development-only logins. Password for these two accounts is password1!.
  INSERT INTO members(login_id,password_hash,name,email,phone_number,role,status,email_verified_at)
  VALUES ('rwx123_manager','$2a$10$n0Q0UaWEChuO9GFcaYOD9uihPQRIqOvLT1XRUPFlQaR8mwaGFOUUa','RWX123 Vessel Manager','rwx123-manager@example.invalid','01000009101','VESSEL_MANAGER','ACTIVE',now()) RETURNING id INTO manager_id;
  INSERT INTO members(login_id,password_hash,name,email,phone_number,role,status,email_verified_at)
  VALUES ('rwx123_field','$2a$10$9vQ87noQlJ68aa1KwJiu5OtbBhdodI0WXf04Z.tgonjUEeOqslEu6','RWX123 Field Manager','rwx123-field@example.invalid','01000009102','FIELD_MANAGER','ACTIVE',now()) RETURNING id INTO field_id;
  FOR j IN 1..3 LOOP
    INSERT INTO members(login_id,password_hash,name,email,phone_number,role,status)
    VALUES ('rwx123_user'||j,'!disabled-demo-login','RWX123 User '||j,
      'rwx123-user'||j||'@example.invalid','0100000920'||j,'USER','ACTIVE') RETURNING id INTO member_ref;
    users := array_append(users,member_ref);
  END LOOP;
  FOR j IN 1..3 LOOP
    INSERT INTO ports(port_code,name,status) VALUES (
      (ARRAY['RWX-IC','RWX-JW','RWX-SB'])[j],
      (ARRAY['시연 인천','시연 자월','시연 승봉'])[j],'ACTIVE') RETURNING id INTO member_ref;
    ports := array_append(ports,member_ref);
  END LOOP;
  INSERT INTO vehicle_models(manufacturer,model_name,vehicle_type,length_mm,width_mm,height_mm,
    curb_weight_kg,max_weight_kg,source,fare_class_code,default_weight_kg,visual_model_key)
  VALUES ('RAMPWAY DEMO','RWX123-PASSENGER','PASSENGER_CAR',4400,1800,1500,1300,1800,
    'RWX123','PASSENGER_CAR',1500,'sedan') RETURNING id INTO model;
  FOR j IN 1..3 LOOP
    INSERT INTO vehicles(member_id,vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,
      curb_weight_kg,is_primary,registration_source)
    VALUES (users[j],model,'99가91'||lpad((2*j-1)::text,2,'0'),'PASSENGER_CAR',4400,1800,1500,
      1300,true,'MANUAL') RETURNING id INTO vehicle_ref;
    master_vehicles := array_append(master_vehicles,vehicle_ref);
  END LOOP;
  INSERT INTO vessels(vessel_code,name,vessel_type,length_mm,width_mm,max_passengers,max_vehicles,
    max_vehicle_weight_kg,max_total_load_kg,description,status)
  VALUES ('RWX123-S40','RWX123 시연선','FERRY',52000,12800,200,50,175277,200000,
    'Synthetic virtual fixture RWX123','ACTIVE') RETURNING id INTO vessel;
  INSERT INTO vessel_decks(vessel_id,deck_name,deck_level,length_mm,width_mm,height_mm,max_weight_kg,
    layout_data,usable_vehicle_area_mm2,protected_vehicle_zones,status)
  VALUES (vessel,'MAIN DECK',1,50200,12800,4500,175277,layout,477240000,'{}','ACTIVE') RETURNING id INTO deck;
  INSERT INTO vessel_assignments(member_id,vessel_id,assigned_by,assigned_at)
    VALUES (manager_id,vessel,admin_id,'2026-11-01 00:00+09');
  FOR a IN 1..2 LOOP
    FOR b IN (a+1)..3 LOOP
      INSERT INTO fares(departure_port_id,arrival_port_id,fare_type,category,amount,status)
      VALUES (ports[a],ports[b],'PASSENGER','ADULT',10000,'ACTIVE'),
             (ports[a],ports[b],'VEHICLE','PASSENGER_CAR',30000,'ACTIVE');
    END LOOP;
  END LOOP;

  FOR day IN SELECT x::date FROM generate_series(date '2026-12-01',date '2027-03-31',interval '1 day') x LOOP
    mode := (day - date '2026-12-01') % 3; -- 0 scheduled, 1 at middle stop, 2 completed
    code := tag||'-'||to_char(day,'YYYYMMDD');
    dep := (day + time '08:00') AT TIME ZONE 'Asia/Seoul';
    mid_arr := dep + interval '75 minutes'; mid_dep := dep + interval '85 minutes';
    fin := dep + interval '160 minutes';
    INSERT INTO voyages(vessel_id,voyage_number,operation_date,scheduled_departure_at,scheduled_arrival_at,
      actual_departure_at,actual_arrival_at,status,status_reason,vehicle_space_policy_snapshot,online_booking_closes_at)
    VALUES (vessel,code,day,dep,fin,CASE WHEN mode>0 THEN dep END,CASE WHEN mode=2 THEN fin END,
      CASE mode WHEN 0 THEN 'SCHEDULED' WHEN 1 THEN 'BOARDING' ELSE 'COMPLETED' END,
      tag,policy,dep-interval '60 minutes') RETURNING id INTO v;
    stops := '{}';
    FOR j IN 1..3 LOOP
      INSERT INTO voyage_stops(voyage_id,port_id,stop_order,scheduled_arrival_at,scheduled_departure_at,
        actual_arrival_at,actual_departure_at,boarding_allowed,alighting_allowed,status,ramp_state,ramp_closed_at,ramp_closed_by)
      VALUES (v,ports[j],j,CASE j WHEN 1 THEN dep-interval '10 minutes' WHEN 2 THEN mid_arr ELSE fin END,
        CASE j WHEN 1 THEN dep WHEN 2 THEN mid_dep END,
        CASE WHEN mode>0 THEN CASE j WHEN 1 THEN dep-interval '10 minutes' WHEN 2 THEN mid_arr WHEN 3 THEN CASE WHEN mode=2 THEN fin END END END,
        CASE WHEN mode>0 THEN CASE j WHEN 1 THEN dep WHEN 2 THEN CASE WHEN mode=2 THEN mid_dep END END END,
        j<3,j>1,
        CASE WHEN mode=0 THEN 'SCHEDULED' WHEN mode=1 THEN (ARRAY['DEPARTED','BOARDING','SCHEDULED'])[j]
          ELSE (ARRAY['DEPARTED','DEPARTED','COMPLETED'])[j] END,
        CASE WHEN mode=1 AND j=2 THEN 'OPEN' ELSE 'CLOSED' END,
        CASE WHEN mode>0 AND j=1 THEN dep WHEN mode=2 AND j=2 THEN mid_dep END,
        CASE WHEN mode>0 AND j=1 OR mode=2 AND j=2 THEN manager_id END) RETURNING id INTO member_ref;
      stops := array_append(stops,member_ref);
      IF j>1 THEN
        INSERT INTO voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status)
        VALUES(v,stops[j-1],stops[j],j-1,'OPEN');
      END IF;
    END LOOP;
    rv_ids := '{}'; pax_ids := '{}'; log_ids := '{}';
    FOR j IN 1..7 LOOP
      board := CASE WHEN j=6 THEN 2 ELSE 1 END;
      dest := CASE WHEN j IN (1,2,7) THEN 2 ELSE 3 END;
      member_ref := CASE j WHEN 1 THEN users[1] WHEN 3 THEN users[2] WHEN 5 THEN users[3] END;
      vehicle_ref := CASE j WHEN 1 THEN master_vehicles[1] WHEN 3 THEN master_vehicles[2] WHEN 5 THEN master_vehicles[3] END;
      plate := '99가91'||lpad(j::text,2,'0'); kg := 1450+10*j;
      SELECT id,fares.amount INTO STRICT pf,pa FROM fares WHERE departure_port_id=ports[board]
        AND arrival_port_id=ports[dest] AND fare_type='PASSENGER' AND category='ADULT' AND status='ACTIVE';
      SELECT id,fares.amount INTO STRICT vf,va FROM fares WHERE departure_port_id=ports[board]
        AND arrival_port_id=ports[dest] AND fare_type='VEHICLE' AND category='PASSENGER_CAR' AND status='ACTIVE';
      amount := pa+va; board_at := CASE board WHEN 1 THEN dep-interval '2 minutes' ELSE mid_dep-interval '2 minutes' END;
      alight_at := CASE dest WHEN 2 THEN mid_arr+interval '2 minutes' ELSE fin+interval '2 minutes' END;
      check_at := CASE board WHEN 1 THEN dep-interval '45 minutes' ELSE mid_arr+interval '1 minute' END;
      load_at := board_at + interval '1 minute';
      res_state := CASE WHEN j=7 THEN 'CANCELLED' WHEN mode=2 OR (mode=1 AND j IN (1,2)) THEN 'COMPLETED' ELSE 'CONFIRMED' END;
      pax_state := CASE WHEN j=7 THEN 'CANCELLED' WHEN mode=2 OR (mode=1 AND j IN (1,2)) THEN 'ALIGHTED'
        WHEN mode=1 AND j IN (3,4,5) THEN 'BOARDED' ELSE 'RESERVED' END;
      vehicle_state := CASE WHEN j=7 THEN 'CANCELLED' WHEN mode=2 OR (mode=1 AND j IN (1,2)) THEN 'UNLOADED'
        WHEN mode=1 AND j IN (3,4,5) THEN 'LOADED' ELSE 'CHECKED_IN' END;
      INSERT INTO reservations(reservation_number,member_id,booker_type,voyage_id,boarding_stop_id,alighting_stop_id,
        boarding_stop_order,alighting_stop_order,booker_name,booker_phone,booker_email,total_amount,status,
        confirmed_at,cancelled_at,cancellation_reason,booking_channel,change_details,fare_snapshot)
      VALUES (code||'-R'||j,member_ref,CASE WHEN member_ref IS NULL THEN 'GUEST' ELSE 'MEMBER' END,v,
        stops[board],stops[dest],board,dest,'RWX123 passenger '||j,'01000009300',
        'rwx123-'||to_char(day,'YYYYMMDD')||'-'||j||'@example.invalid',amount,res_state,
        dep-interval '1 day',CASE WHEN j=7 THEN dep-interval '2 hours' END,
        CASE WHEN j=7 THEN 'Synthetic cancellation' END,'ONSITE',jsonb_build_object('testMarker',tag),
        jsonb_build_object('passengerFareId',pf,'vehicleFareId',vf,'totalAmount',amount)) RETURNING id INTO r;
      INSERT INTO passengers(reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,
        fare_amount,ticket_number,status,boarded_at,alighted_at,boarding_order,alighting_order)
      VALUES (r,pf,'RWX123 driver '||j,date '1990-01-01','ADULT',75,pa,code||'-T'||j,pax_state,
        CASE WHEN pax_state IN ('BOARDED','ALIGHTED') THEN board_at END,
        CASE WHEN pax_state='ALIGHTED' THEN alight_at END,board,dest) RETURNING id INTO pax;
      INSERT INTO reservation_vehicles(reservation_id,vehicle_id,driver_passenger_id,fare_id,plate_number,
        vehicle_type,length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,fare_amount,status,spec_source,
        checked_in_at,loaded_at,unloaded_at,voyage_id,member_id,booker_type,yard_state,allocated_space_pool,
        vehicle_model_id,boarding_order,alighting_order)
      VALUES (r,vehicle_ref,pax,vf,plate,'PASSENGER_CAR',4400,1800,1500,kg,CASE WHEN j<>7 THEN kg END,va,
        CASE WHEN j=7 THEN 'CANCELLED' ELSE 'CHECKED_IN' END,'MANUAL',CASE WHEN j<>7 THEN check_at END,
        NULL,NULL,v,member_ref,
        CASE WHEN member_ref IS NULL THEN 'GUEST' ELSE 'MEMBER' END,
        CASE WHEN j<>7 THEN 'WAITING' END,
        'GENERAL',model,board,dest) RETURNING id INTO rv;
      rv_ids := array_append(rv_ids,rv); pax_ids := array_append(pax_ids,pax);
      INSERT INTO payments(reservation_id,order_number,payment_key,provider,payment_method,amount,status,
        requested_at,paid_at,idempotency_key)
      VALUES(r,code||'-P'||j,code||'-KEY'||j,'DEMO','CARD',amount,CASE WHEN j=7 THEN 'REFUNDED' ELSE 'PAID' END,
        dep-interval '1 day',dep-interval '1 day'+interval '1 minute',code||'-PI'||j) RETURNING id INTO pay;
      IF j=7 THEN
        INSERT INTO refunds(payment_id,requested_by,refund_key,idempotency_key,cancellation_amount,cancellation_fee,
          refund_amount,refund_details,reason,status,requested_at,refunded_at)
        VALUES(pay,admin_id,code||'-F',code||'-FI',amount,0,amount,jsonb_build_object('testMarker',tag),
          'Synthetic cancellation','COMPLETED',dep-interval '2 hours',dep-interval '119 minutes');
        log_ids := array_append(log_ids,NULL::bigint);
      ELSE
        INSERT INTO plate_logs(reservation_vehicle_id,port_id,recognition_type,original_plate_number,plate_number,
          detection_confidence,ocr_confidence,status,recognized_at,recognition_session_id,voyage_stop_id,voyage_id,matched_at,matched_by)
        VALUES(rv,ports[board],'ENTRY',plate,plate,0.99,0.99,'SUCCESS',check_at-interval '1 minute',
          code||'-CAM'||j,stops[board],v,check_at,field_id) RETURNING id INTO log_id;
        log_ids := array_append(log_ids,log_id);
        INSERT INTO vehicle_events(reservation_vehicle_id,voyage_stop_id,voyage_id,actor_id,event_type,plate_log_id,
          idempotency_key,occurred_at,details)
        VALUES(rv,stops[board],v,field_id,'CHECK_IN',log_id,code||'-CI'||j,check_at,jsonb_build_object('testMarker',tag));
        INSERT INTO vehicle_events(reservation_vehicle_id,voyage_stop_id,voyage_id,actor_id,event_type,measured_weight_kg,
          idempotency_key,occurred_at,details)
        VALUES(rv,stops[board],v,field_id,'WEIGH',kg,code||'-W'||j,check_at+interval '10 seconds',jsonb_build_object('testMarker',tag));
      END IF;
    END LOOP;
    FOR j IN 1..3 LOOP
      INSERT INTO stop_assignments(member_id,voyage_stop_id,assigned_by,assigned_at)
      VALUES(field_id,stops[j],admin_id,dep-interval '1 day');
    END LOOP;
    SELECT jsonb_build_object('testMarker',tag,'synthetic',true,'requiresRevalidation',true,'voyageId',v,
      'segmentRevisions',jsonb_agg(jsonb_build_object('segmentId',id,'revision',placement_input_revision) ORDER BY segment_order))
      INTO snap FROM voyage_segments WHERE voyage_id=v;
    plan1 := NULL; plan2 := NULL;
    FOR k IN 1..(CASE WHEN mode=0 THEN 1 ELSE 2 END) LOOP
      INSERT INTO placement_jobs(voyage_stop_id,voyage_id,previous_plan_id,requested_by,status,input_snapshot,
        rules_version,requested_at,started_at,finished_at,execution_mode,request_source,request_key)
      VALUES(stops[k],v,CASE WHEN k=2 THEN plan1 END,manager_id,'SUCCEEDED',snap,'SYNTHETIC-DEMO',
        CASE k WHEN 1 THEN dep-interval '30 minutes' ELSE mid_arr+interval '4 minutes' END,
        CASE k WHEN 1 THEN dep-interval '29 minutes' ELSE mid_arr+interval '4 minutes 10 seconds' END,
        CASE k WHEN 1 THEN dep-interval '28 minutes' ELSE mid_arr+interval '5 minutes' END,
        CASE k WHEN 1 THEN 'FINAL' ELSE 'REARRANGEMENT' END,'STAFF',code||'-J'||k) RETURNING id INTO job;
      INSERT INTO placement_plans(voyage_stop_id,previous_plan_id,version,plan_type,algorithm_version,status,
        total_vehicle_count,total_vehicle_weight_kg,input_snapshot,validation_result,created_by,approved_by,approved_at,
        change_reason,voyage_id,vessel_id,job_id,execution_mode,candidate_rank)
      VALUES(stops[k],CASE WHEN k=2 THEN plan1 END,1,'AUTO','SYNTHETIC-DEMO',
        'DRAFT',
        CASE WHEN mode=0 OR k=2 THEN 4 ELSE 5 END,
        CASE WHEN mode=0 THEN 5900 WHEN k=1 THEN 7400 ELSE 5980 END,
        snap,CASE WHEN mode>0 THEN '{"valid":false,"validationScope":"SYNTHETIC_DEMO","requiresRevalidation":true,"physicalRampStatus":"UNVERIFIED","animationEligible":false}'::jsonb END,
        manager_id,NULL,NULL,
        'RWX123 synthetic plan',v,vessel,job,CASE k WHEN 1 THEN 'FINAL' ELSE 'REARRANGEMENT' END,1)
      RETURNING id INTO member_ref;
      IF k=1 THEN plan1 := member_ref; ELSE plan2 := member_ref; END IF;
      FOR j IN 1..6 LOOP
        IF (k=1 AND j<=5 AND NOT (mode=0 AND j=5)) OR (k=2 AND j IN (3,4,5,6)) THEN
          INSERT INTO vehicle_placements(placement_plan_id,reservation_vehicle_id,vessel_deck_id,x_mm,y_mm,
            rotation_deg,length_mm,width_mm,height_mm,weight_kg,loading_order,unloading_order,is_fixed,voyage_id,vessel_id)
          VALUES(member_ref,rv_ids[j],deck,positions_x[j],positions_y[j],0,4400,1800,1500,1450+10*j,
            CASE WHEN k=1 THEN j ELSE j-2 END,CASE WHEN k=1 THEN j ELSE j-2 END,k=2 AND j<6,v,vessel);
        END IF;
      END LOOP;
      IF mode>0 THEN
        UPDATE placement_plans SET status='APPROVED',approved_by=manager_id,
          approved_at=CASE k WHEN 1 THEN dep-interval '20 minutes' ELSE mid_arr+interval '6 minutes' END
        WHERE id=member_ref;
        IF k=2 THEN UPDATE placement_plans SET status='SUPERSEDED' WHERE id=plan1; END IF;
      END IF;
      IF mode=0 THEN
        INSERT INTO unplaced_vehicles(placement_plan_id,reservation_vehicle_id,voyage_id,reason_code,details)
        VALUES(member_ref,rv_ids[5],v,'DEMO_UNASSIGNED',jsonb_build_object('testMarker',tag));
      END IF;
    END LOOP;
    FOR j IN 1..6 LOOP
      board := CASE WHEN j=6 THEN 2 ELSE 1 END; dest := CASE WHEN j IN (1,2) THEN 2 ELSE 3 END;
      board_at := CASE board WHEN 1 THEN dep-interval '2 minutes' ELSE mid_dep-interval '2 minutes' END;
      alight_at := CASE dest WHEN 2 THEN mid_arr+interval '2 minutes' ELSE fin+interval '2 minutes' END;
      vehicle_state := CASE WHEN mode=2 OR (mode=1 AND j IN (1,2)) THEN 'UNLOADED'
        WHEN mode=1 AND j IN (3,4,5) THEN 'LOADED' ELSE 'CHECKED_IN' END;
      IF vehicle_state IN ('LOADED','UNLOADED') THEN
        UPDATE reservation_vehicles SET status=vehicle_state,loaded_at=board_at+interval '1 minute',
          unloaded_at=CASE WHEN vehicle_state='UNLOADED' THEN alight_at END,
          yard_state=CASE WHEN vehicle_state='UNLOADED' THEN 'LEFT' END WHERE id=rv_ids[j];
      END IF;
      IF mode=2 OR (mode=1 AND j IN (1,2,3,4,5)) THEN
        INSERT INTO passenger_events(passenger_id,reservation_id,voyage_stop_id,voyage_id,actor_id,event_type,occurred_at)
        SELECT pax_ids[j],reservation_id,stops[board],v,field_id,'BOARD',board_at FROM reservation_vehicles WHERE id=rv_ids[j];
        INSERT INTO vehicle_events(reservation_vehicle_id,voyage_stop_id,voyage_id,actor_id,event_type,placement_plan_id,
          idempotency_key,occurred_at,details)
        VALUES(rv_ids[j],stops[board],v,field_id,'LOAD',CASE board WHEN 1 THEN plan1 ELSE plan2 END,
          code||'-L'||j,board_at+interval '1 minute',jsonb_build_object('testMarker',tag));
      END IF;
      IF mode=2 OR (mode=1 AND j IN (1,2)) THEN
        INSERT INTO passenger_events(passenger_id,reservation_id,voyage_stop_id,voyage_id,actor_id,event_type,occurred_at)
        SELECT pax_ids[j],reservation_id,stops[dest],v,field_id,'ALIGHT',alight_at FROM reservation_vehicles WHERE id=rv_ids[j];
        INSERT INTO vehicle_events(reservation_vehicle_id,voyage_stop_id,voyage_id,actor_id,event_type,
          idempotency_key,occurred_at,details)
        VALUES(rv_ids[j],stops[dest],v,field_id,'UNLOAD',code||'-U'||j,alight_at,jsonb_build_object('testMarker',tag));
      END IF;
    END LOOP;
  END LOOP;
END $seed$;
COMMIT;

SELECT date_trunc('month',v.operation_date)::date AS month, count(DISTINCT v.id) AS voyages,
  count(DISTINCT r.id) AS reservations, count(DISTINCT p.id) AS plans
FROM public.voyages v LEFT JOIN public.reservations r ON r.voyage_id=v.id
LEFT JOIN public.placement_plans p ON p.voyage_id=v.id
WHERE v.status_reason='RWX123' GROUP BY 1 ORDER BY 1;
