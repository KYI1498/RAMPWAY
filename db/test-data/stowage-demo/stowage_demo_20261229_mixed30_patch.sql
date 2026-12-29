-- Patch only the two isolated 2026-12-29 synthetic vehicle model rows.
-- Does not recreate or modify any voyage, reservation, passenger or vehicle.
\set ON_ERROR_STOP on
BEGIN;
SET LOCAL lock_timeout = '5s';
LOCK TABLE public.vehicle_models IN SHARE ROW EXCLUSIVE MODE;
DO $patch$
DECLARE
  small_count integer;
  medium_count integer;
  total_count integer;
BEGIN
  IF current_database()<>'rampway' THEN RAISE EXCEPTION 'Expected development database rampway'; END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns
      WHERE table_schema='public' AND table_name='vehicle_models' AND column_name='visual_model_key') THEN
    RAISE EXCEPTION 'vehicle_models.visual_model_key is missing; apply the schema migration first';
  END IF;
  SELECT count(*) INTO small_count FROM public.vehicle_models
    WHERE model_name='S40-DEMO-20261229-SMALL'
      AND vehicle_type='PASSENGER_CAR' AND (length_mm,width_mm,height_mm)=(3595,1595,1460);
  SELECT count(*) INTO medium_count FROM public.vehicle_models
    WHERE model_name='S40-DEMO-20261229-MEDIUM'
      AND vehicle_type='PASSENGER_CAR' AND (length_mm,width_mm,height_mm)=(4845,1835,1455);
  SELECT count(*) INTO total_count FROM public.vehicle_models
    WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM');
  IF small_count<>1 OR medium_count<>1 OR total_count<>2 THEN
    RAISE EXCEPTION 'Expected exactly one demo small and one demo medium model with their recorded specs';
  END IF;
  IF EXISTS (SELECT 1 FROM public.vehicle_models
      WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM')
        AND visual_model_key IS NOT NULL
        AND visual_model_key<>CASE model_name
          WHEN 'S40-DEMO-20261229-SMALL' THEN 'compact_car' ELSE 'sedan' END) THEN
    RAISE EXCEPTION 'A demo model already has a different visual key; review before patching';
  END IF;
  UPDATE public.vehicle_models SET visual_model_key=CASE model_name
      WHEN 'S40-DEMO-20261229-SMALL' THEN 'compact_car'
      WHEN 'S40-DEMO-20261229-MEDIUM' THEN 'sedan' END
    WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM');
END $patch$;
COMMIT;

SELECT model_name,vehicle_type,length_mm,width_mm,height_mm,visual_model_key
FROM public.vehicle_models WHERE model_name IN ('S40-DEMO-20261229-SMALL','S40-DEMO-20261229-MEDIUM') ORDER BY model_name;
