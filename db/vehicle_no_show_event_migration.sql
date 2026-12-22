-- 미탑승 처리 이력을 저장하기 위한 이벤트 유형 추가.
BEGIN;
ALTER TABLE public.vehicle_events
  DROP CONSTRAINT vehicle_events_event_type_check;
ALTER TABLE public.vehicle_events
  ADD CONSTRAINT vehicle_events_event_type_check CHECK (event_type IN (
    'CHECK_IN','WEIGH','LOAD','UNLOAD','SCALE_ASSIGN','SCALE_RELEASE',
    'YARD_ENTRY','YARD_EXIT','REENTRY','POSITION','BARRIER','NO_SHOW'
  ));
COMMIT;
