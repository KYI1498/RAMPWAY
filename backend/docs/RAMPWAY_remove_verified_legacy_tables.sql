-- Run only after stopping application writers and taking a restorable database backup.
-- The comparison must run immediately after cutover verification, before any new writes.
BEGIN;
LOCK TABLE public.members, public.reservations, public.vessels, public.voyages IN SHARE ROW EXCLUSIVE MODE;
DO $$
DECLARE
    name text;
    differs boolean;
BEGIN
    IF obj_description('public.rampway_social_accounts_records'::regclass, 'pg_class')
            IS DISTINCT FROM 'supplemental records migrated v1' THEN
        RAISE EXCEPTION 'A verified supplemental migration is required';
    END IF;

    FOREACH name IN ARRAY ARRAY['rampway_social_accounts', 'site_inquiries', 'site_cancellation_requests',
                       'admin_operation_audits', 'admin_notifications', 'sailing_schedules', 'vessel_fares']
    LOOP
        IF to_regclass('public.' || name) IS NULL THEN CONTINUE; END IF;
        EXECUTE format('LOCK TABLE public.%I IN ACCESS EXCLUSIVE MODE', name);
        EXECUTE format(
            'SELECT EXISTS (SELECT 1 FROM public.%I old FULL JOIN public.%I new USING (id)
                            WHERE to_jsonb(old) IS DISTINCT FROM to_jsonb(new))', name, name || '_records')
            INTO differs;
        IF differs THEN RAISE EXCEPTION 'Data differs. Retaining legacy table %', name; END IF;
    END LOOP;

    IF to_regclass('public.round_trip_orders') IS NOT NULL OR to_regclass('public.round_trip_legs') IS NOT NULL THEN
        LOCK TABLE public.round_trip_orders, public.round_trip_legs IN ACCESS EXCLUSIVE MODE;
        IF EXISTS (
            WITH old_pairs AS (
                SELECT o.order_number, l.direction, l.reservation_id FROM public.round_trip_orders o
                JOIN public.round_trip_legs l ON l.order_id = o.id
            ), current_pairs AS (
                SELECT r.round_trip_order_number AS order_number, 'OUTBOUND' AS direction, r.id AS reservation_id
                FROM public.reservations r WHERE r.round_trip_order_number IS NOT NULL
                UNION ALL
                SELECT r.round_trip_order_number, 'RETURN', leg.id
                FROM public.reservations r JOIN public.reservations leg ON leg.round_trip_root_id = r.id
                WHERE r.round_trip_order_number IS NOT NULL
            )
            SELECT 1 FROM old_pairs o FULL JOIN current_pairs c USING (order_number, direction, reservation_id)
            WHERE o.order_number IS NULL OR c.order_number IS NULL
        ) THEN
            RAISE EXCEPTION 'Round-trip data differs. Retaining legacy tables';
        END IF;
    END IF;
END
$$;

-- RESTRICT is implicit. Dependencies left by any other consumer cause the transaction to fail.
DROP TABLE IF EXISTS public.round_trip_legs;
DROP TABLE IF EXISTS public.round_trip_orders;
DROP TABLE IF EXISTS public.rampway_social_accounts;
DROP TABLE IF EXISTS public.site_inquiries;
DROP TABLE IF EXISTS public.site_cancellation_requests;
DROP TABLE IF EXISTS public.admin_operation_audits;
DROP TABLE IF EXISTS public.admin_notifications;
DROP TABLE IF EXISTS public.sailing_schedules;
DROP TABLE IF EXISTS public.vessel_fares;
COMMIT;
