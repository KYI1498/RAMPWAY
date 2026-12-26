-- ============================================================================
-- RampWay 통합 시연용 운항편 초기화(삭제) SQL (2027-01-01 ~ 2027-01-03)
-- 대상: DEMO-20270101-01, DEMO-20270102-01, DEMO-20270103-01
-- ============================================================================

DO $$
DECLARE
    v_voyage_id bigint;
BEGIN
    FOR v_voyage_id IN
        SELECT id FROM public.voyages
        WHERE voyage_number IN ('DEMO-20270101-01', 'DEMO-20270102-01', 'DEMO-20270103-01')
    LOOP
        DELETE FROM public.vehicle_events
        WHERE reservation_vehicle_id IN (SELECT id FROM public.reservation_vehicles WHERE voyage_id = v_voyage_id);

        DELETE FROM public.plate_logs
        WHERE voyage_id = v_voyage_id;

        DELETE FROM public.vehicle_placements
        WHERE placement_plan_id IN (SELECT id FROM public.placement_plans WHERE voyage_id = v_voyage_id)
           OR reservation_vehicle_id IN (SELECT id FROM public.reservation_vehicles WHERE voyage_id = v_voyage_id);

        DELETE FROM public.unplaced_vehicles
        WHERE placement_plan_id IN (SELECT id FROM public.placement_plans WHERE voyage_id = v_voyage_id);

        DELETE FROM public.placement_plans WHERE voyage_id = v_voyage_id;
        DELETE FROM public.placement_jobs WHERE voyage_id = v_voyage_id;

        DELETE FROM public.reservation_vehicles WHERE voyage_id = v_voyage_id;
        DELETE FROM public.passengers WHERE reservation_id IN (SELECT id FROM public.reservations WHERE voyage_id = v_voyage_id);
        DELETE FROM public.reservations WHERE voyage_id = v_voyage_id;
        DELETE FROM public.stop_assignments WHERE voyage_stop_id IN (SELECT id FROM public.voyage_stops WHERE voyage_id = v_voyage_id);
        DELETE FROM public.voyage_segments WHERE voyage_id = v_voyage_id;
        DELETE FROM public.voyage_stops WHERE voyage_id = v_voyage_id;
        DELETE FROM public.voyages WHERE id = v_voyage_id;

        RAISE NOTICE '삭제 완료: voyage_id=%', v_voyage_id;
    END LOOP;
END $$;
