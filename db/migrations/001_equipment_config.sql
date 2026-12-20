-- Manual PostgreSQL migration. Run only after reviewing the target and taking a backup.
-- Existing compatible columns and their defaults are left unchanged.
BEGIN;
DO $migration$
DECLARE
    t text;
    col record;
BEGIN
    FOREACH t IN ARRAY ARRAY['vessels', 'ports'] LOOP
        IF to_regclass(format('public.%I', t)) IS NULL THEN
            RAISE EXCEPTION 'Missing table public.%', t;
        END IF;
        SELECT data_type, is_nullable INTO col
          FROM information_schema.columns
         WHERE table_schema='public' AND table_name=t AND column_name='equipment_config';
        IF NOT FOUND THEN
            IF t = 'vessels' THEN
                EXECUTE format('ALTER TABLE public.%I ADD COLUMN equipment_config jsonb NOT NULL DEFAULT ''{"cameras": []}''::jsonb', t);
            ELSE
                EXECUTE format('ALTER TABLE public.%I ADD COLUMN equipment_config jsonb NOT NULL DEFAULT ''{}''::jsonb', t);
            END IF;
            EXECUTE format('ALTER TABLE public.%I ALTER COLUMN equipment_config DROP DEFAULT', t);
        ELSIF col.data_type <> 'jsonb' OR col.is_nullable <> 'NO' THEN
            RAISE EXCEPTION 'Incompatible public.%.equipment_config: % nullable=%', t, col.data_type, col.is_nullable;
        END IF;
    END LOOP;
END
$migration$;
COMMIT;
