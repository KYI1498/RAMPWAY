-- Existing plate_logs only. Back up before applying to a production database.
BEGIN;
SET LOCAL lock_timeout = '5s';
ALTER TABLE public.plate_logs
    ADD COLUMN IF NOT EXISTS camera_id varchar(50),
    ADD COLUMN IF NOT EXISTS plate_crop bytea,
    ADD COLUMN IF NOT EXISTS plate_crop_content_type varchar(40);
CREATE INDEX IF NOT EXISTS idx_plate_logs_camera_id_recognized_at
    ON public.plate_logs (camera_id, recognized_at DESC);
COMMIT;
