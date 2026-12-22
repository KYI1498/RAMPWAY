BEGIN;
ALTER TABLE public.voyage_stops
  ADD COLUMN IF NOT EXISTS ramp_state varchar(10) NOT NULL DEFAULT 'CLOSED',
  ADD COLUMN IF NOT EXISTS ramp_closed_at timestamptz,
  ADD COLUMN IF NOT EXISTS ramp_closed_by bigint;
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname='voyage_stops_ramp_state_check') THEN
    ALTER TABLE public.voyage_stops ADD CONSTRAINT voyage_stops_ramp_state_check
      CHECK (ramp_state IN ('OPEN','CLOSED') AND (ramp_closed_at IS NULL OR ramp_state='CLOSED'));
  END IF;
END $$;
COMMIT;
