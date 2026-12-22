BEGIN;
SET LOCAL lock_timeout = '5s';
-- 선체 깊이는 갑판 높이와 별개이며 미확인 값은 NULL로 둔다.
ALTER TABLE public.vessels ADD COLUMN IF NOT EXISTS depth_mm integer;
DO $depth$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid='public.vessels'::regclass
                     AND conname='vessels_depth_mm_positive') THEN
        ALTER TABLE public.vessels ADD CONSTRAINT vessels_depth_mm_positive
            CHECK (depth_mm IS NULL OR depth_mm > 0);
    END IF;
END
$depth$;
LOCK TABLE public.plate_logs IN ACCESS EXCLUSIVE MODE;

DO $migration$
DECLARE
    id_type text;
    code_type text;
    code_att smallint;
    conflict_count bigint;
    before_count bigint;
    after_count bigint;
BEGIN
    SELECT count(*) INTO before_count FROM public.plate_logs;
    SELECT format_type(atttypid, atttypmod) INTO id_type
      FROM pg_attribute WHERE attrelid='public.plate_logs'::regclass
        AND attname='camera_id' AND NOT attisdropped;
    SELECT format_type(atttypid, atttypmod), attnum INTO code_type, code_att
      FROM pg_attribute WHERE attrelid='public.plate_logs'::regclass
        AND attname='camera_code' AND NOT attisdropped;
    IF (id_type IS NOT NULL AND id_type <> 'character varying(50)')
       OR (code_type IS NOT NULL AND code_type <> 'character varying(50)') THEN
        RAISE EXCEPTION 'Unexpected camera column type; review required';
    END IF;
    IF id_type IS NULL AND code_type IS NOT NULL THEN
        ALTER TABLE public.plate_logs RENAME COLUMN camera_code TO camera_id;
    ELSIF id_type IS NULL THEN
        ALTER TABLE public.plate_logs ADD COLUMN camera_id varchar(50);
    ELSIF code_type IS NOT NULL THEN
        EXECUTE 'SELECT count(*) FROM public.plate_logs
                 WHERE camera_id IS NOT NULL AND camera_code IS NOT NULL
                   AND camera_id <> camera_code' INTO conflict_count;
        IF conflict_count <> 0 THEN
            RAISE EXCEPTION 'Camera identifier conflict: % rows', conflict_count;
        END IF;
        IF EXISTS (
            SELECT 1 FROM pg_depend d
            WHERE d.refobjid='public.plate_logs'::regclass AND d.refobjsubid=code_att
              AND NOT (
                (d.classid='pg_constraint'::regclass AND d.objid IN
                  (SELECT oid FROM pg_constraint WHERE conrelid='public.plate_logs'::regclass
                   AND conname='plate_logs_camera_code_check'))
                OR
                (d.classid='pg_class'::regclass AND d.objid IN
                  (SELECT indexrelid FROM pg_index WHERE indrelid='public.plate_logs'::regclass
                   AND indexrelid=to_regclass('public.idx_plate_logs_camera_code')))
              )
        ) THEN
            RAISE EXCEPTION 'Unexpected camera_code dependency; review required';
        END IF;
        EXECUTE 'UPDATE public.plate_logs SET camera_id=camera_code
                 WHERE camera_id IS NULL AND camera_code IS NOT NULL';
        ALTER TABLE public.plate_logs DROP COLUMN camera_code;
    END IF;
    SELECT count(*) INTO after_count FROM public.plate_logs;
    IF before_count <> after_count THEN
        RAISE EXCEPTION 'Row count changed';
    END IF;
    RAISE NOTICE 'plate_logs rows preserved: %', after_count;
END
$migration$;

ALTER TABLE public.plate_logs
    ADD COLUMN IF NOT EXISTS plate_crop bytea,
    ADD COLUMN IF NOT EXISTS plate_crop_content_type varchar(40);

DO $types$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid='public.plate_logs'::regclass
        AND attname='plate_crop' AND format_type(atttypid,atttypmod)='bytea' AND NOT attisdropped)
       OR NOT EXISTS (SELECT 1 FROM pg_attribute WHERE attrelid='public.plate_logs'::regclass
        AND attname='plate_crop_content_type'
        AND format_type(atttypid,atttypmod)='character varying(40)' AND NOT attisdropped) THEN
        RAISE EXCEPTION 'Unexpected crop column type; review required';
    END IF;
END
$types$;

DROP INDEX IF EXISTS public.idx_plate_logs_camera_code;
CREATE INDEX IF NOT EXISTS idx_plate_logs_camera_id_recognized_at
    ON public.plate_logs (camera_id, recognized_at DESC);

DO $vessel$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.vessels WHERE id=1 AND vessel_code='DB01')
       OR NOT EXISTS (SELECT 1 FROM public.vessel_decks WHERE id=1 AND vessel_id=1) THEN
        RAISE EXCEPTION 'Expected test vessel/deck not found';
    END IF;
    -- DB01의 선체 제원을 반영한다.
    UPDATE public.vessels SET name='대부고속페리호', length_mm=56470, width_mm=13500, depth_mm=3000, updated_at=now()
      WHERE id=1 AND vessel_code='DB01';
    UPDATE public.vessel_decks
       SET length_mm=50200, width_mm=12800, max_weight_kg=140221.6,
           usable_vehicle_area_mm2=324538000,
           layout_data=CASE WHEN (layout_data #> '{weight_budget,vehicle_limit_kg}') IS NOT NULL
             THEN jsonb_set(layout_data, '{weight_budget,vehicle_limit_kg}', to_jsonb(140221.6::numeric))
             ELSE layout_data END,
           updated_at=now()
     WHERE id=1 AND vessel_id=1;
END
$vessel$;
COMMIT;
