-- Compatible manual migration: unknown depth remains NULL for existing vessels.
BEGIN;
ALTER TABLE public.vessels ADD COLUMN IF NOT EXISTS depth_mm integer;
DO $migration$
BEGIN
 IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='vessels' AND column_name='depth_mm' AND data_type='integer' AND is_nullable='YES') THEN
  RAISE EXCEPTION 'vessels.depth_mm must be a nullable integer';
 END IF;
 IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conrelid='public.vessels'::regclass AND conname='vessels_depth_mm_positive_check') THEN
  ALTER TABLE public.vessels ADD CONSTRAINT vessels_depth_mm_positive_check CHECK (depth_mm IS NULL OR depth_mm > 0);
 END IF;
END $migration$;
COMMIT;
