-- 제공자 식별자 컬럼을 추가하는 기존 회원 마이그레이션 이후 적용한다.
ALTER TABLE members ALTER COLUMN phone_number DROP NOT NULL;
ALTER TABLE members DROP CONSTRAINT IF EXISTS members_phone_or_social_ck;
ALTER TABLE members ADD CONSTRAINT members_phone_or_social_ck CHECK (
    phone_number IS NOT NULL OR google_subject IS NOT NULL OR naver_subject IS NOT NULL OR kakao_subject IS NOT NULL
);
