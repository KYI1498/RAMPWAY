-- 기존 장비 설정과 데이터를 보존하며 누락된 컬럼만 추가한다.
BEGIN;
ALTER TABLE public.ports
    ADD COLUMN IF NOT EXISTS equipment_config jsonb NOT NULL DEFAULT '{}'::jsonb;
ALTER TABLE public.vessels
    ADD COLUMN IF NOT EXISTS equipment_config jsonb NOT NULL DEFAULT '{}'::jsonb;
COMMIT;
