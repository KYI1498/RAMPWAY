-- 기존 DB에 이메일 변경 코드의 회원 범위와 조회 인덱스를 추가한다.
BEGIN;
ALTER TABLE public.guest_email_challenges
    ALTER COLUMN purpose TYPE VARCHAR(12),
    DROP CONSTRAINT guest_email_challenges_purpose_check,
    ADD CONSTRAINT guest_email_challenges_purpose_check
        CHECK (purpose IN ('CREATE', 'MANAGE', 'SIGNUP', 'EMAIL_CHANGE')),
    ADD COLUMN member_id BIGINT REFERENCES public.members(id),
    ADD CONSTRAINT guest_email_challenges_member_scope_check
        CHECK ((purpose = 'EMAIL_CHANGE') = (member_id IS NOT NULL));
CREATE INDEX guest_email_challenges_member_ix
    ON public.guest_email_challenges (member_id, created_at DESC) WHERE member_id IS NOT NULL;
COMMIT;
