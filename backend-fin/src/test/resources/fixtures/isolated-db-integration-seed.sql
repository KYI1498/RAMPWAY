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
 (910001,'it-super-admin','fixture','Test administrator','it-admin@example.invalid','00000000001','SUPER_ADMIN','ACTIVE'),
 (910002,'it-user','fixture','Test user','it-user@example.invalid','00000000002','USER','ACTIVE'),
 (910003,'it-vessel-manager','fixture','Test vessel manager','it-manager@example.invalid','00000000003','VESSEL_MANAGER','ACTIVE');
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
COMMIT;
