-- Manual PostgreSQL migration for exact fractional millimetres.
-- Widen only numeric columns; never coerce other types.
BEGIN;
DO $migration$
DECLARE
    c text;
    col record;
BEGIN
    FOREACH c IN ARRAY ARRAY['x_mm', 'y_mm'] LOOP
        SELECT data_type, numeric_precision, numeric_scale INTO col
          FROM information_schema.columns
         WHERE table_schema='public' AND table_name='vehicle_placements' AND column_name=c;
        IF NOT FOUND OR col.data_type <> 'numeric' THEN
            RAISE EXCEPTION 'Missing or non-numeric public.vehicle_placements.%', c;
        END IF;
        IF col.numeric_precision IS NOT NULL OR col.numeric_scale IS NOT NULL THEN
            EXECUTE format('ALTER TABLE public.vehicle_placements ALTER COLUMN %I TYPE numeric USING %I::numeric', c, c);
        END IF;
    END LOOP;
END
$migration$;
COMMIT;
