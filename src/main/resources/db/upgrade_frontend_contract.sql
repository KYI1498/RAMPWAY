-- 기존 DB에서 도메인 연동 계약 컬럼을 추가한다.
BEGIN;
ALTER TABLE public.members
    ADD COLUMN IF NOT EXISTS inquiries JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(inquiries) = 'array'),
    ADD COLUMN IF NOT EXISTS notifications JSONB NOT NULL DEFAULT '[]' CHECK (jsonb_typeof(notifications) = 'array'),
    ADD COLUMN IF NOT EXISTS naver_subject VARCHAR(255) UNIQUE,
    ADD COLUMN IF NOT EXISTS kakao_subject VARCHAR(255) UNIQUE;
ALTER TABLE public.vehicle_models ADD COLUMN IF NOT EXISTS fare_class_code VARCHAR(30);
COMMIT;
