-- Apply only after identifying this vessel and verifying its deck. No plans or positions are changed.
BEGIN;
DO $change$
DECLARE v public.vessels%ROWTYPE;
BEGIN
 SELECT * INTO v FROM public.vessels WHERE id=1 AND vessel_code='seedc5e2914dd3' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Target vessel identity mismatch'; END IF;
 IF NOT EXISTS (SELECT 1 FROM public.vessel_decks d WHERE d.id=1 AND d.vessel_id=v.id AND d.length_mm=50200 AND d.width_mm=12800 AND d.height_mm=4500 AND d.layout_data->>'profile'='STERN_40') THEN
  RAISE EXCEPTION 'Target deck does not match';
 END IF;
 IF v.length_mm=56470 AND v.width_mm=13500 AND v.depth_mm=3000 THEN RAISE NOTICE 'Already applied'; RETURN; END IF;
 IF v.length_mm IS DISTINCT FROM 65000 OR v.width_mm IS DISTINCT FROM 14000 OR v.depth_mm IS NOT NULL THEN
  RAISE EXCEPTION 'Unexpected prior hull dimensions; inspect before proceeding';
 END IF;
 UPDATE public.vessels SET length_mm=56470,width_mm=13500,depth_mm=3000 WHERE id=v.id;
END $change$;
COMMIT;
