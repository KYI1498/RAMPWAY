BEGIN;
DO $rollback$
DECLARE v public.vessels%ROWTYPE;
BEGIN
 SELECT * INTO v FROM public.vessels WHERE id=1 AND vessel_code='seedc5e2914dd3' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION 'Target vessel identity mismatch'; END IF;
 IF v.length_mm=65000 AND v.width_mm=14000 AND v.depth_mm IS NULL THEN RAISE NOTICE 'Already restored'; RETURN; END IF;
 IF v.length_mm IS DISTINCT FROM 56470 OR v.width_mm IS DISTINCT FROM 13500 OR v.depth_mm IS DISTINCT FROM 3000 THEN
  RAISE EXCEPTION 'Hull changed since migration; refusing to overwrite';
 END IF;
 UPDATE public.vessels SET length_mm=65000,width_mm=14000,depth_mm=NULL WHERE id=v.id;
END $rollback$;
COMMIT;
-- Keep the nullable column and check for compatibility with any other newly populated vessel.
