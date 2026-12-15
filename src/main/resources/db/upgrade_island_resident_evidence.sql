BEGIN;
-- 온라인 증빙은 별도 키로 암호화해 회원 행에 저장하고 신청의 메타데이터와 연결한다.
ALTER TABLE members ADD COLUMN island_resident_evidence BYTEA;
COMMIT;
