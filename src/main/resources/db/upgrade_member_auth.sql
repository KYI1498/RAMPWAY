-- 기존 v4 DB에 계정 복구·Google 계정·가입 이메일 인증 컬럼을 추가한다.
BEGIN;
ALTER TABLE public.members
    ADD COLUMN IF NOT EXISTS login_id_mail_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS password_reset_requested_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS password_reset_token_hash VARCHAR(255),
    ADD COLUMN IF NOT EXISTS google_subject VARCHAR(255) UNIQUE;
ALTER TABLE public.guest_email_challenges
    ADD COLUMN IF NOT EXISTS signup_verified_at TIMESTAMPTZ,
    DROP CONSTRAINT guest_email_challenges_purpose_check,
    ADD CONSTRAINT guest_email_challenges_purpose_check CHECK (purpose IN ('CREATE','MANAGE','SIGNUP'));
COMMIT;
