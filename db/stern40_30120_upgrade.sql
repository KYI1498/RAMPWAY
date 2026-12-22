-- Manual PostgreSQL migration for the centered STERN_40 contract in 45fd2ac.
-- Review vessel 1 / deck 1 and the approved load limit before running.
-- Execute the entire script on the intended database. Never use it as startup SQL.

BEGIN;
SET LOCAL rampway.allow_stern40_upgrade = 'on';
SET LOCAL lock_timeout = '5s';

DO $upgrade$
DECLARE
    vessel_row public.vessels%ROWTYPE;
    deck_row public.vessel_decks%ROWTYPE;
    next_layout jsonb;
BEGIN
    IF current_database() NOT IN ('rampway', 'rampway_v74_fixture')
       OR current_setting('rampway.allow_stern40_upgrade', true) IS DISTINCT FROM 'on' THEN
        RAISE EXCEPTION 'Select the intended RampWay database and explicitly enable rampway.allow_stern40_upgrade';
    END IF;

    SELECT * INTO STRICT vessel_row FROM public.vessels WHERE id = 1 FOR UPDATE;
    SELECT * INTO STRICT deck_row FROM public.vessel_decks WHERE id = 1 AND vessel_id = 1 FOR UPDATE;

    IF vessel_row.length_mm IS DISTINCT FROM 56470
       OR vessel_row.width_mm IS DISTINCT FROM 13500
       OR vessel_row.depth_mm IS DISTINCT FROM 3000
       OR vessel_row.max_total_load_kg IS NULL OR vessel_row.max_total_load_kg < 175277
       OR deck_row.length_mm IS DISTINCT FROM 50200
       OR deck_row.width_mm IS DISTINCT FROM 12800
       OR deck_row.height_mm IS DISTINCT FROM 4500
       OR deck_row.layout_data->>'profile' IS DISTINCT FROM 'STERN_40'
       OR deck_row.layout_data->>'unit' IS DISTINCT FROM 'mm'
       OR deck_row.layout_data->'boundary' IS DISTINCT FROM '[[-6400,0],[6400,0],[6400,50200],[-6400,50200]]'::jsonb
       OR ((deck_row.max_weight_kg, deck_row.usable_vehicle_area_mm2, deck_row.layout_data#>>'{height_zones,1,z_min_mm}')
          IS DISTINCT FROM (140221.600::numeric, 324538000::bigint, '32400'::text)
       AND (deck_row.max_weight_kg, deck_row.usable_vehicle_area_mm2, deck_row.layout_data#>>'{height_zones,1,z_min_mm}')
          IS DISTINCT FROM (175277::numeric, 477240000::bigint, '30120'::text)) THEN
        RAISE EXCEPTION 'Vessel or deck does not match the known old or new centered STERN_40 geometry';
    END IF;

    IF EXISTS (
        SELECT 1
        FROM public.placement_plans p
        JOIN public.voyage_stops s ON s.id = p.voyage_stop_id
        JOIN public.voyages v ON v.id = s.voyage_id
        WHERE v.vessel_id = vessel_row.id AND s.actual_departure_at IS NULL
          AND s.status = 'BOARDING' AND p.status = 'APPROVED'
    ) THEN
        RAISE EXCEPTION 'An approved plan is in use for boarding; review the plan before changing deck geometry';
    END IF;

    next_layout := deck_row.layout_data || $layout${
        "coordinate_system": {"origin":[0,0,0],"x_axis":"TRANSVERSE","y_axis":"HEIGHT","z_axis":"BOW_TO_STERN"},
        "parking_boundary": [[-5800,6600],[5800,6600],[5800,49600],[-5800,49600]],
        "height_zones": [
            {"id":"BOW_OPEN","name":"\uc120\uc218 \uac1c\ubc29 \uad6c\uc5ed","z_min_mm":6600,"z_max_mm":30120,"max_height_mm":4500},
            {"id":"STERN_RESTRICTED","name":"\uc120\ubbf8 \ub192\uc774 \uc81c\ud55c \uad6c\uc5ed","z_min_mm":30120,"z_max_mm":50200,"max_height_mm":3000}
        ],
        "obstacles": [{"id":"CENTER_CASING","type":"CASING","x_min_mm":-800,"x_max_mm":800,"z_min_mm":42900,"z_max_mm":49900,
                       "exclusion_zone":{"x_min_mm":-1400,"x_max_mm":1400,"z_min_mm":41900,"z_max_mm":50200}}],
        "lanes": [],
        "lane_policy": {"type":"DYNAMIC","require_path_validation":true,"require_swept_footprint_validation":true},
        "ramps": [{"id":"BOW_RAMP","z_mm":0,"x_center_mm":0}],
        "areas": {"usable_parking_area_mm2":477240000,"bow_parking_area_mm2":272832000,"stern_parking_area_mm2":204408000}
    }$layout$::jsonb;

    UPDATE public.vessel_decks
    SET max_weight_kg = 175277,
        usable_vehicle_area_mm2 = 477240000,
        layout_data = next_layout,
        updated_at = transaction_timestamp()
    WHERE id = deck_row.id AND vessel_id = vessel_row.id
      AND (max_weight_kg, usable_vehicle_area_mm2, layout_data)
          IS DISTINCT FROM (175277::numeric, 477240000::bigint, next_layout);
END
$upgrade$;

SELECT id, vessel_id, max_weight_kg, usable_vehicle_area_mm2,
       layout_data#>>'{height_zones,1,z_min_mm}' AS covered_start_mm
FROM public.vessel_decks WHERE id = 1 AND vessel_id = 1;

COMMIT;
