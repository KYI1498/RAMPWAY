-- Manual PostgreSQL migration. No camera identifiers are fabricated or backfilled.
BEGIN;
DO $migration$
DECLARE
    c text;
    col record;
BEGIN
    IF to_regclass('public.plate_logs') IS NULL THEN
        RAISE EXCEPTION 'Missing table public.plate_logs';
    END IF;
    FOREACH c IN ARRAY ARRAY['camera_id', 'camera_code'] LOOP
        SELECT data_type, character_maximum_length, is_nullable INTO col
          FROM information_schema.columns
         WHERE table_schema='public' AND table_name='plate_logs' AND column_name=c;
        IF NOT FOUND THEN
            EXECUTE format('ALTER TABLE public.plate_logs ADD COLUMN %I varchar(50)', c);
        ELSIF col.data_type <> 'character varying' OR col.character_maximum_length <> 50 OR col.is_nullable <> 'YES' THEN
            RAISE EXCEPTION 'Incompatible public.plate_logs.%', c;
        END IF;
    END LOOP;
END
$migration$;
COMMIT;
