-- The synthetic registration formerly used by TEST-V74-16; never delete a referenced vehicle.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE vehicles, reservation_vehicles IN SHARE ROW EXCLUSIVE MODE;
DO $guard$ BEGIN
  IF current_database() <> 'rampway' OR NOT EXISTS (
    SELECT 1 FROM vehicles v WHERE v.id=1292 AND v.plate_number='V74RW004'
      AND v.whitelist_organization='Synthetic fixture' AND v.whitelist_type='CONTRACT'
      AND v.whitelist_enabled AND v.member_id IS NULL AND v.registration_source='MANUAL'
      AND NOT EXISTS (SELECT 1 FROM reservation_vehicles rv WHERE rv.whitelist_vehicle_id=v.id OR rv.vehicle_id=v.id))
  THEN RAISE EXCEPTION 'Synthetic registration changed or still referenced'; END IF;
END $guard$;
DELETE FROM vehicles WHERE id=1292 AND plate_number='V74RW004';
COMMIT;
