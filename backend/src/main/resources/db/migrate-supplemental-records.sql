-- 이전 버전의 테이블이 있는 경우에만 이관합니다. 이전 버전의 쓰기를 멈춘 뒤 앱을 기동합니다.
-- 검증에 실패하면 이 DO 전체가 취소됩니다. 원본 테이블은 이 단계에서 제거하지 않습니다.
DO $$
DECLARE
    name text;
    projection text;
    has_mismatch boolean;
    schedule_constraint record;
BEGIN
    IF obj_description('public.rampway_social_accounts_records'::regclass, 'pg_class') = 'supplemental records migrated v1' THEN
        RETURN;
    END IF;

    FOREACH name IN ARRAY ARRAY['rampway_social_accounts', 'site_inquiries', 'site_cancellation_requests',
                       'admin_operation_audits', 'admin_notifications', 'sailing_schedules', 'vessel_fares']
    LOOP
        IF to_regclass('public.' || name) IS NULL THEN CONTINUE; END IF;
        projection := name || '_records';
        EXECUTE format('LOCK TABLE public.%I IN ACCESS EXCLUSIVE MODE', name);
        EXECUTE format('SELECT setval(%L, greatest(1, coalesce(max(id), 0)), count(*) > 0) FROM public.%I',
                       'public.' || projection || '_id_seq', name);
        EXECUTE format('INSERT INTO public.%I SELECT * FROM public.%I ORDER BY id', projection, name);
        EXECUTE format(
            'SELECT EXISTS (SELECT 1 FROM public.%I old FULL JOIN public.%I new USING (id)
                            WHERE to_jsonb(old) IS DISTINCT FROM to_jsonb(new))', name, projection)
            INTO has_mismatch;
        IF has_mismatch THEN
            RAISE EXCEPTION 'Supplemental migration verification failed: %', name;
        END IF;
    END LOOP;

    IF to_regclass('public.round_trip_orders') IS NOT NULL OR to_regclass('public.round_trip_legs') IS NOT NULL THEN
        IF to_regclass('public.round_trip_orders') IS NULL OR to_regclass('public.round_trip_legs') IS NULL THEN
            RAISE EXCEPTION 'Round-trip migration requires both legacy tables';
        END IF;
        LOCK TABLE public.round_trip_orders, public.round_trip_legs IN ACCESS EXCLUSIVE MODE;
        IF EXISTS (
            SELECT o.id FROM public.round_trip_orders o LEFT JOIN public.round_trip_legs l ON l.order_id = o.id
            GROUP BY o.id HAVING count(l.reservation_id) <> 2
        ) THEN
            RAISE EXCEPTION 'Round-trip migration found an incomplete order';
        END IF;
        IF EXISTS (
            SELECT 1 FROM public.round_trip_legs l JOIN public.reservations r ON r.id = l.reservation_id
            JOIN public.round_trip_legs outbound ON outbound.order_id = l.order_id AND outbound.direction = 'OUTBOUND'
            JOIN public.round_trip_orders o ON o.id = l.order_id
            WHERE (r.round_trip_root_id IS NOT NULL AND
                        (l.direction = 'OUTBOUND' OR r.round_trip_root_id <> outbound.reservation_id))
               OR (r.round_trip_order_number IS NOT NULL AND
                        (l.direction = 'RETURN' OR r.round_trip_order_number <> o.order_number))
        ) THEN
            RAISE EXCEPTION 'Round-trip migration conflicts with an existing reservation link';
        END IF;
        UPDATE public.reservations r SET round_trip_root_id = outbound.reservation_id
        FROM public.round_trip_legs inbound JOIN public.round_trip_legs outbound ON outbound.order_id = inbound.order_id
        WHERE inbound.direction = 'RETURN' AND outbound.direction = 'OUTBOUND' AND r.id = inbound.reservation_id;
        UPDATE public.reservations r SET round_trip_order_number = o.order_number
        FROM public.round_trip_legs l JOIN public.round_trip_orders o ON o.id = l.order_id
        WHERE l.direction = 'OUTBOUND' AND r.id = l.reservation_id;
        IF EXISTS (
            SELECT 1 FROM public.round_trip_orders o
            JOIN public.round_trip_legs l ON l.order_id = o.id
            LEFT JOIN public.reservations root ON root.round_trip_order_number = o.order_number
            LEFT JOIN public.reservations child ON child.round_trip_root_id = root.id
            WHERE (CASE l.direction WHEN 'OUTBOUND' THEN root.id ELSE child.id END)
                  IS DISTINCT FROM l.reservation_id
        ) THEN
            RAISE EXCEPTION 'Round-trip migration verification failed';
        END IF;
    END IF;

    IF EXISTS (
        SELECT 1 FROM public.voyages v
        LEFT JOIN public.sailing_schedules_records s ON s.id = v.schedule_id AND s.vessel_id = v.vessel_id
        WHERE v.schedule_id IS NOT NULL AND s.id IS NULL
    ) THEN
        RAISE EXCEPTION 'Voyage has an unmatched sailing schedule';
    END IF;
    FOR schedule_constraint IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'public.voyages'::regclass AND contype = 'f'
          AND confrelid = to_regclass('public.sailing_schedules')
    LOOP
        EXECUTE format('ALTER TABLE public.voyages DROP CONSTRAINT %I', schedule_constraint.conname);
    END LOOP;
    COMMENT ON VIEW public.rampway_social_accounts_records IS 'supplemental records migrated v1';
END
$$
^^^ END OF SCRIPT ^^^
