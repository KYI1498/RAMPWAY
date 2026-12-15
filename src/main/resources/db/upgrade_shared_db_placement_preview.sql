BEGIN;
-- 온라인 AI 판정은 기존 VIRTUAL 배치안에 저장하고 식별자의 중복을 막는다.
CREATE UNIQUE INDEX IF NOT EXISTS placement_plans_virtual_preview_id_uq
    ON placement_plans ((input_snapshot->>'previewId'))
    WHERE execution_mode = 'VIRTUAL' AND input_snapshot->>'previewId' IS NOT NULL;
COMMIT;
