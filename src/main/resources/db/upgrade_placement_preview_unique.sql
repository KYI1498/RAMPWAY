-- 이미 예약에 사용한 배치 판정 ID는 다른 요청에서 재사용할 수 없다.
CREATE UNIQUE INDEX IF NOT EXISTS reservations_placement_preview_uq
    ON reservations ((fare_snapshot ->> 'placementPreviewId'))
    WHERE fare_snapshot ->> 'placementPreviewId' IS NOT NULL;
