-- 선체 깊이 스키마와 DB01 개발용 제원을 준비한다. 기존 갑판 데이터는 변경하지 않는다.
BEGIN;
ALTER TABLE public.vessels ADD COLUMN IF NOT EXISTS depth_mm integer;
DO $depth$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
                   WHERE conrelid = 'public.vessels'::regclass
                     AND conname = 'vessels_depth_mm_positive') THEN
        ALTER TABLE public.vessels ADD CONSTRAINT vessels_depth_mm_positive
            CHECK (depth_mm IS NULL OR depth_mm > 0);
    END IF;
END
$depth$;
-- 개발용 DB01만 갱신한다. 다른 선박의 미확인 깊이는 NULL로 남긴다.
UPDATE public.vessels
   SET name = '대부고속페리호', length_mm = 56470, width_mm = 13500, depth_mm = 3000
 WHERE vessel_code = 'DB01';
COMMIT;
