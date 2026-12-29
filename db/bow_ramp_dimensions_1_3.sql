-- BOW_RAMP dimensions for vessel_decks 1 and 3 only. PostgreSQL JSONB.
-- This records dimensions only. It does not certify slope or load capacity.
BEGIN;
DO $$
DECLARE n integer;
BEGIN
  PERFORM id FROM public.vessel_decks WHERE id IN (1, 3) ORDER BY id FOR UPDATE;
  SELECT count(*) INTO n FROM public.vessel_decks WHERE id IN (1, 3)
    AND jsonb_typeof(layout_data->'ramps') = 'array';
  IF n <> 2 THEN RAISE EXCEPTION 'Expected two decks with ramp arrays'; END IF;
  SELECT count(*) INTO n FROM public.vessel_decks d WHERE d.id IN (1, 3)
    AND (SELECT count(*) FROM jsonb_array_elements(d.layout_data->'ramps') r
         WHERE r->>'id' = 'BOW_RAMP') = 1;
  IF n <> 2 THEN RAISE EXCEPTION 'Expected exactly one BOW_RAMP per deck'; END IF;
END $$;

-- Before
SELECT id, vessel_id, layout_data->'ramps' AS ramps
FROM public.vessel_decks WHERE id IN (1, 3) ORDER BY id;

UPDATE public.vessel_decks d
SET layout_data = jsonb_set(d.layout_data, '{ramps}',
  (SELECT jsonb_agg(
    CASE WHEN r.value->>'id' = 'BOW_RAMP' THEN
      jsonb_set(jsonb_set(r.value, '{width_mm}', '5800'::jsonb, true),
                '{length_mm}', '4600'::jsonb, true)
    ELSE r.value END ORDER BY r.ordinality)
   FROM jsonb_array_elements(d.layout_data->'ramps') WITH ORDINALITY AS r(value, ordinality)),
  false)
WHERE d.id IN (1, 3) AND EXISTS (
  SELECT 1 FROM jsonb_array_elements(d.layout_data->'ramps') r
  WHERE r->>'id' = 'BOW_RAMP'
    AND (r->'width_mm' IS DISTINCT FROM '5800'::jsonb
      OR r->'length_mm' IS DISTINCT FROM '4600'::jsonb))
RETURNING id, layout_data->'ramps' AS ramps;

COMMIT;
-- After
SELECT id, vessel_id, layout_data->'ramps' AS ramps
FROM public.vessel_decks WHERE id IN (1, 3) ORDER BY id;
