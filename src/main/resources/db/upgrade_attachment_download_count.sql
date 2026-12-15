-- 기존 DB에 첨부별 다운로드 수를 추가하고 기존 첨부는 0건부터 집계한다.
ALTER TABLE attachments
    ADD COLUMN IF NOT EXISTS download_count BIGINT NOT NULL DEFAULT 0 CHECK (download_count >= 0);
