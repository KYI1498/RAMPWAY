BEGIN;

-- 기존 승인 정보와 진행 중인 신청을 분리해 갱신 심사 중에도 기존 자격을 유지한다.
ALTER TABLE members ADD COLUMN island_resident_application JSONB
    CHECK (jsonb_typeof(island_resident_application) = 'object'
        AND island_resident_application ?& ARRAY['applicationId','portId','status','submittedAt']
        AND (island_resident_application->>'status') IN ('PENDING','APPROVED','REJECTED'));
CREATE INDEX members_resident_pending_ix
    ON members ((island_resident_application->>'submittedAt'), id)
    WHERE island_resident_application->>'status' = 'PENDING';

-- 관리자 백엔드가 확인한 결과를 신청 상태와 예약 자격에 원자적으로 기록한다.
CREATE FUNCTION decide_island_resident_application(
    target_id BIGINT, application_id UUID, reviewer_id BIGINT,
    decision TEXT, valid_until DATE, rejection_reason TEXT
) RETURNS BOOLEAN LANGUAGE plpgsql AS $$
DECLARE
    reviewed_at TIMESTAMPTZ := clock_timestamp();
BEGIN
    IF decision IS NULL OR decision NOT IN ('APPROVED','REJECTED') OR NOT EXISTS (
        SELECT 1 FROM members WHERE id = reviewer_id AND status = 'ACTIVE'
            AND deleted_at IS NULL AND role IN ('ADMIN','SUPER_ADMIN')
    ) OR target_id = reviewer_id THEN
        RAISE EXCEPTION 'Invalid resident review' USING ERRCODE = '23514';
    END IF;
    IF (decision = 'APPROVED' AND (valid_until IS NULL
        OR valid_until < (reviewed_at AT TIME ZONE 'Asia/Seoul')::date OR rejection_reason IS NOT NULL))
        OR (decision = 'REJECTED' AND (valid_until IS NOT NULL
            OR length(btrim(coalesce(rejection_reason,''))) NOT BETWEEN 1 AND 300)) THEN
        RAISE EXCEPTION 'Invalid resident review data' USING ERRCODE = '23514';
    END IF;
    UPDATE members
    SET island_resident_application = island_resident_application || jsonb_strip_nulls(jsonb_build_object(
            'status', decision, 'reviewedBy', reviewer_id, 'reviewedAt', reviewed_at,
            'rejectionReason', rejection_reason)),
        island_resident_verification = CASE WHEN decision = 'APPROVED'
            THEN jsonb_build_object('portId', (island_resident_application->>'portId')::bigint,
                'verifiedBy', reviewer_id, 'verifiedAt', reviewed_at, 'validUntil', valid_until)
            ELSE island_resident_verification END
    WHERE id = target_id AND status = 'ACTIVE' AND deleted_at IS NULL AND role = 'USER'
        AND island_resident_application->>'status' = 'PENDING'
        AND island_resident_application->>'applicationId' = application_id::text
        AND (decision = 'REJECTED' OR EXISTS (SELECT 1 FROM ports
            WHERE id = (island_resident_application->>'portId')::bigint AND status = 'ACTIVE'));
    RETURN FOUND;
END;
$$;

-- 온라인 증빙은 별도 키로 암호화해 회원 행에 저장하고 신청의 메타데이터와 연결한다.
ALTER TABLE members ADD COLUMN island_resident_evidence BYTEA;
COMMIT;
