-- Remove only unreferenced, explicitly marked legacy daily synthetic registrations.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE vehicles, reservation_vehicles IN SHARE ROW EXCLUSIVE MODE;
DO $guard$ BEGIN
  IF current_database() <> 'rampway' THEN RAISE EXCEPTION 'Expected rampway'; END IF;
END $guard$;
CREATE TEMP TABLE orphan_daily_w ON COMMIT DROP AS
SELECT v.id FROM vehicles v WHERE v.plate_number ~ '^V74D[0-9]{10}$'
  AND v.whitelist_organization='Synthetic daily fixture' AND v.member_id IS NULL
  AND v.registration_source='MANUAL' AND v.whitelist_type='CONTRACT' AND v.whitelist_enabled
  AND v.whitelist_valid_until=to_date(substr(v.plate_number,5,8),'YYYYMMDD')
  AND NOT EXISTS (SELECT 1 FROM reservation_vehicles rv WHERE rv.whitelist_vehicle_id=v.id OR rv.vehicle_id=v.id);
DO $guard$ BEGIN
  IF (SELECT count(*) FROM orphan_daily_w) <> 375
  THEN RAISE EXCEPTION 'Unexpected orphan count; review before deleting'; END IF;
END $guard$;
DELETE FROM vehicles WHERE id IN (SELECT id FROM orphan_daily_w);
COMMIT;
