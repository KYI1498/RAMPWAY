-- Synthetic integration-test prerequisites only. Never run in the application DB.
BEGIN;
DO $guard$
BEGIN
    IF current_database() !~ '^rampway_codex_it_[0-9_]+$' THEN
        RAISE EXCEPTION 'Isolated integration database required';
    END IF;
END
$guard$;
INSERT INTO members(id,login_id,password_hash,name,email,phone_number,role,status)
VALUES
 (910001,'superadmin','fixture','Test administrator','it-admin@example.invalid','00000000001','SUPER_ADMIN','ACTIVE'),
 (910002,'it-user','fixture','Test user','it-user@example.invalid','00000000002','USER','ACTIVE'),
 (910003,'vesselmanager','fixture','Test vessel manager','it-manager@example.invalid','00000000003','VESSEL_MANAGER','ACTIVE');
INSERT INTO ports(id,port_code,name,status) VALUES
 (910001,'IT-P1','Synthetic port 1','ACTIVE'),(910002,'IT-P2','Synthetic port 2','ACTIVE');
INSERT INTO vessels(id,vessel_code,name,vessel_type,length_mm,width_mm,max_passengers,max_vehicles,
                    max_vehicle_weight_kg,max_total_load_kg,status,equipment_config)
VALUES (910001,'IT-V1','Synthetic ferry','CAR_FERRY',56470,13500,100,20,175277,200000,'ACTIVE','{"cameras": []}');
INSERT INTO voyages(id,vessel_id,voyage_number,operation_date,scheduled_departure_at,scheduled_arrival_at,status)
VALUES (910001,910001,'IT-VOYAGE','2026-01-01','2026-01-01 01:00:00+00','2026-01-01 02:00:00+00','SCHEDULED');
INSERT INTO voyage_stops(id,voyage_id,port_id,stop_order,scheduled_arrival_at,scheduled_departure_at)
VALUES (910001,910001,910001,1,'2026-01-01 00:50:00+00','2026-01-01 01:00:00+00'),
       (910002,910001,910002,2,'2026-01-01 02:00:00+00','2026-01-01 02:10:00+00');
INSERT INTO vessel_assignments(id,member_id,vessel_id,assigned_by)
VALUES (910001,910003,910001,910001);
INSERT INTO plate_logs(id,port_id,voyage_id,voyage_stop_id,recognition_type,status,recognition_session_id)
VALUES (910001,910001,910001,910001,'ENTRY','SUCCESS','00000000-0000-0000-0000-000000910001');

-- Boarding demonstration prerequisites; synthetic and isolated only.
INSERT INTO members(id,login_id,password_hash,name,email,phone_number,role,status)
VALUES(910004,'fieldmanager','fixture','Test field manager','it-field@example.invalid','00000000004','FIELD_MANAGER','ACTIVE');
INSERT INTO stop_assignments(member_id,voyage_stop_id,assigned_by) VALUES(910004,910001,910001),(910004,910002,910001);
UPDATE vessels SET description='SYNTHETIC TEST ONLY',max_total_load_kg=175277 WHERE id=910001;
INSERT INTO vessel_decks(id,vessel_id,deck_name,length_mm,width_mm,height_mm,max_weight_kg,usable_vehicle_area_mm2,layout_data,protected_vehicle_zones)
VALUES(910001,910001,'Synthetic deck',50200,12800,4500,175277,324538000,'{"profile": "STERN_40", "unit": "mm", "coordinate_system": {"origin": [0, 0, 0], "x_axis": "TRANSVERSE", "y_axis": "HEIGHT", "z_axis": "BOW_TO_STERN"}, "boundary": [[0, 0], [12800, 0], [12800, 50200], [0, 50200]], "height_zones": [{"id": "STERN_RESTRICTED", "z_min_mm": 30120, "z_max_mm": 50200, "max_height_mm": 3000}], "obstacles": [{"id": "ENGINE_CASING", "type": "CASING", "x_min_mm": 5600, "x_max_mm": 7200, "z_min_mm": 42900, "z_max_mm": 49900, "exclusion_zone": {"x_min_mm": 5000, "x_max_mm": 7800, "z_min_mm": 41900, "z_max_mm": 50200}}], "lanes": [{"center_x_mm": 3310, "width_mm": 2490, "z_start_mm": 6600, "z_end_mm": 24000}, {"center_x_mm": 6400, "width_mm": 2490, "z_start_mm": 6600, "z_end_mm": 24000}, {"center_x_mm": 9490, "width_mm": 2490, "z_start_mm": 6600, "z_end_mm": 24000}, {"center_x_mm": 1550, "width_mm": 1900, "z_start_mm": 24000, "z_end_mm": 49600}, {"center_x_mm": 4050, "width_mm": 1900, "z_start_mm": 24000, "z_end_mm": 49600}, {"center_x_mm": 8750, "width_mm": 1900, "z_start_mm": 24000, "z_end_mm": 49600}, {"center_x_mm": 11250, "width_mm": 1900, "z_start_mm": 24000, "z_end_mm": 49600}], "ramps": [], "ramp_visual_status": "VISUAL_ONLY_NO_PHYSICAL_GEOMETRY", "v74": {"profileId": "STERN_40", "geometryFingerprint": "17a150bb3bf64f444057a1573d7bd9ddef27eaefcfddffd8c29a2ad2d4a4ac57", "coordinateContract": "X_FROM_PORT_6400_Y_FROM_BOW", "capRatio": 1.0, "vehicleTypes": {"910001": "MEDIUM"}, "areaBasis": "V74_FIXED_GRID"}}'::jsonb,'{"basis": "V74_CASING_CLEARANCE", "zones": [{"id": "CASING_CLEARANCE", "x_min_mm": 5000, "x_max_mm": 7800, "z_min_mm": 41900, "z_max_mm": 50200}]}'::jsonb);
INSERT INTO vehicle_models(id,manufacturer,model_name,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg)
VALUES(910001,'Test','Synthetic medium','PASSENGER_CAR',5460,1900,1495,2000);
INSERT INTO fares(id,departure_port_id,arrival_port_id,fare_type,category,amount) VALUES
(910001,910001,910002,'PASSENGER','ADULT',10000),(910002,910001,910002,'VEHICLE','PASSENGER_CAR',20000);
INSERT INTO reservations(id,reservation_number,member_id,booker_type,voyage_id,boarding_stop_id,alighting_stop_id,booker_name,booker_phone,booker_email,total_amount,status,confirmed_at,boarding_stop_order,alighting_stop_order)
SELECT 910000+n,'IT-BOARDING-'||n,910002,'MEMBER',910001,910001,910002,'Synthetic booker','00000000002','it-user@example.invalid',30000,'CONFIRMED',now(),1,2 FROM generate_series(1,4) n;
INSERT INTO passengers(id,reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,fare_amount,ticket_number)
SELECT 910000+n,910000+n,910001,'Synthetic passenger','1990-01-01','ADULT',70,10000,'IT-BOARDING-TICKET-'||n FROM generate_series(1,4) n;
INSERT INTO reservation_vehicles(id,reservation_id,driver_passenger_id,fare_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,weight_kg,fare_amount,voyage_id,member_id,booker_type,spec_source,vehicle_model_id,allocated_space_pool)
SELECT 910000+n,910000+n,910000+n,910002,'12가'||(9100+n),'PASSENGER_CAR',5460,1900,1495,2000,20000,910001,910002,'MEMBER','MANUAL',910001,'GENERAL' FROM generate_series(1,4) n;

COMMIT;
