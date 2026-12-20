-- DEV ONLY. Removes only rows created by dev-only-synth16-reproduce.sql.
BEGIN;
DO $cleanup$
DECLARE
    rids bigint[];
    vids bigint[];
    whitelist_ids bigint[];
BEGIN
    IF current_database() <> 'rampway_v74_fixture'
       OR current_setting('rampway.allow_test_seed', true) IS DISTINCT FROM 'on' THEN
        RAISE EXCEPTION 'Use rampway_v74_fixture and explicitly enable rampway.allow_test_seed';
    END IF;
    PERFORM pg_advisory_xact_lock(hashtext('V74-FIX16'));
    SELECT array_agg(id) INTO rids FROM reservations
    WHERE change_details->>'testMarker'='V74-FIX16'
      AND reservation_number ~ '^TEST-V74-FIX16-(00[1-9]|01[0-6])$'
      AND voyage_id=1;
    IF rids IS NULL THEN RETURN; END IF;
    SELECT array_agg(id) INTO vids FROM reservation_vehicles WHERE reservation_id=ANY(rids);
    SELECT array_agg(whitelist_vehicle_id) INTO whitelist_ids FROM reservation_vehicles
    WHERE reservation_id=ANY(rids) AND whitelist_vehicle_id IS NOT NULL;
    IF EXISTS (
        SELECT 1 FROM placement_plans p
        CROSS JOIN LATERAL jsonb_array_elements(COALESCE(p.input_snapshot->'vehicles','[]'::jsonb)) v
        WHERE v->>'id' IN (SELECT unnest(vids)::text)
    ) THEN
        RAISE EXCEPTION 'Fixture vehicles are referenced by a saved plan; preserve the plan and stop';
    END IF;
    -- Other references (placements, events, payments, etc.) are protected by foreign keys.
    -- Any such reference aborts the transaction.
    DELETE FROM reservation_vehicles WHERE reservation_id=ANY(rids);
    DELETE FROM vehicles WHERE id=ANY(whitelist_ids) AND plate_number='V74FIX004'
      AND whitelist_organization='Synthetic fixture' AND member_id IS NULL;
    DELETE FROM passengers WHERE reservation_id=ANY(rids);
    DELETE FROM reservations WHERE id=ANY(rids);
END
$cleanup$;
COMMIT;
