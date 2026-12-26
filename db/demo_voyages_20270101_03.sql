-- ============================================================================
-- RampWay 통합 시연용 운항편 더미 데이터 생성 SQL (2027-01-01 ~ 2027-01-03)
-- - 노선: 인천(1) -> 자월(2) -> 승봉(3) -> 대이작(4) -> 인천(5) (5기항지 전체)
-- - 출항 시각: 07:50:00+09 (선박 관리자 화면 기본 출항 시간과 일치)
-- - 담당 배정: fieldmanager(id=2)에 인천 기항지(stop_order=1) stop_assignments 자동 배정
-- - 포함 차량 (날짜별 총 11대):
--   1) 카메라 0(ENTRY) + LED 시연용 (RESERVED, 인천->자월): 81고5020, 05더4721, 43거2362
--   2) 카메라 1(LOADING) / 배치용 (CHECKED_IN, 인천->자월): 12루7324, 12서8652
--   3) 화이트리스트 우선 선적 (CHECKED_IN, WHITELIST):
--      99테c5e2(우편, 인천->자월), 85가9001(생필품, 인천->승봉), 85가9002(계약, 인천->대이작)
--   4) 경유지 하선/신규 승선/최종 하선 (CHECKED_IN):
--      21가1001(자월->대이작), 22나2002(승봉->인천), 23다3003(인천->인천)
-- ※ 재실행 전에는 demo_voyages_20270101_03_reset.sql 로 먼저 삭제하세요.
-- ============================================================================

DO $$
DECLARE
    v_vessel_id        bigint := 1;  -- 대부고속페리호 (DB01)
    v_field_manager_id bigint := 2;  -- fieldmanager
    v_assigned_by      bigint := 1;  -- superadmin
    v_date             date;
    v_tag              text;
    v_voyage_number    text;
    v_voyage_id        bigint;
    v_s1               bigint;       -- 인천 (출발)
    v_s2               bigint;       -- 자월
    v_s3               bigint;       -- 승봉
    v_s4               bigint;       -- 대이작
    v_s5               bigint;       -- 인천 (최종 도착)
    v_res_id           bigint;
    v_pax_id           bigint;
    v_board_id         bigint;
    v_alight_id        bigint;
    rec                record;
BEGIN
    FOREACH v_date IN ARRAY ARRAY[
        DATE '2027-01-01',
        DATE '2027-01-02',
        DATE '2027-01-03'
    ]
    LOOP
        v_tag := to_char(v_date, 'YYYYMMDD');
        v_voyage_number := 'DEMO-' || v_tag || '-01';

        -- 이미 같은 운항편이 있으면 건너뜀
        IF EXISTS (SELECT 1 FROM public.voyages WHERE voyage_number = v_voyage_number) THEN
            RAISE NOTICE '이미 존재하여 건너뜀: %', v_voyage_number;
            CONTINUE;
        END IF;

        -- 1. 운항편 생성 (07:50 출항 ~ 11:30 최종 귀항)
        INSERT INTO public.voyages (
            vessel_id, voyage_number, operation_date,
            scheduled_departure_at, scheduled_arrival_at,
            status, online_booking_closes_at
        ) VALUES (
            v_vessel_id,
            v_voyage_number,
            v_date,
            (v_date || ' 07:50:00+09')::timestamptz,
            (v_date || ' 11:30:00+09')::timestamptz,
            'BOARDING',
            (v_date || ' 06:50:00+09')::timestamptz
        )
        RETURNING id INTO v_voyage_id;

        -- 2. 기항지 5개 생성: 인천 -> 자월 -> 승봉 -> 대이작 -> 인천
        INSERT INTO public.voyage_stops (
            voyage_id, port_id, stop_order,
            scheduled_arrival_at, scheduled_departure_at,
            boarding_allowed, alighting_allowed,
            reservation_deadline_at, boarding_deadline_at,
            status, ramp_state
        ) VALUES (
            v_voyage_id, 1, 1,
            NULL, (v_date || ' 07:50:00+09')::timestamptz,
            true, false,
            (v_date || ' 06:50:00+09')::timestamptz, (v_date || ' 07:40:00+09')::timestamptz,
            'BOARDING', 'OPEN'
        ) RETURNING id INTO v_s1;

        INSERT INTO public.voyage_stops (
            voyage_id, port_id, stop_order,
            scheduled_arrival_at, scheduled_departure_at,
            boarding_allowed, alighting_allowed,
            reservation_deadline_at, boarding_deadline_at,
            status, ramp_state
        ) VALUES (
            v_voyage_id, 2, 2,
            (v_date || ' 08:40:00+09')::timestamptz, (v_date || ' 08:50:00+09')::timestamptz,
            true, true,
            (v_date || ' 07:50:00+09')::timestamptz, (v_date || ' 08:45:00+09')::timestamptz,
            'SCHEDULED', 'CLOSED'
        ) RETURNING id INTO v_s2;

        INSERT INTO public.voyage_stops (
            voyage_id, port_id, stop_order,
            scheduled_arrival_at, scheduled_departure_at,
            boarding_allowed, alighting_allowed,
            reservation_deadline_at, boarding_deadline_at,
            status, ramp_state
        ) VALUES (
            v_voyage_id, 3, 3,
            (v_date || ' 09:20:00+09')::timestamptz, (v_date || ' 09:30:00+09')::timestamptz,
            true, true,
            (v_date || ' 08:30:00+09')::timestamptz, (v_date || ' 09:25:00+09')::timestamptz,
            'SCHEDULED', 'CLOSED'
        ) RETURNING id INTO v_s3;

        INSERT INTO public.voyage_stops (
            voyage_id, port_id, stop_order,
            scheduled_arrival_at, scheduled_departure_at,
            boarding_allowed, alighting_allowed,
            reservation_deadline_at, boarding_deadline_at,
            status, ramp_state
        ) VALUES (
            v_voyage_id, 4, 4,
            (v_date || ' 10:00:00+09')::timestamptz, (v_date || ' 10:10:00+09')::timestamptz,
            true, true,
            (v_date || ' 09:10:00+09')::timestamptz, (v_date || ' 10:05:00+09')::timestamptz,
            'SCHEDULED', 'CLOSED'
        ) RETURNING id INTO v_s4;

        INSERT INTO public.voyage_stops (
            voyage_id, port_id, stop_order,
            scheduled_arrival_at, scheduled_departure_at,
            boarding_allowed, alighting_allowed,
            status, ramp_state
        ) VALUES (
            v_voyage_id, 1, 5,
            (v_date || ' 11:30:00+09')::timestamptz, NULL,
            false, true,
            'SCHEDULED', 'CLOSED'
        ) RETURNING id INTO v_s5;

        -- 3. 운항 구간 4개 생성 (1->2, 2->3, 3->4, 4->5)
        INSERT INTO public.voyage_segments (voyage_id, departure_stop_id, arrival_stop_id, segment_order, status)
        VALUES
            (v_voyage_id, v_s1, v_s2, 1, 'OPEN'),
            (v_voyage_id, v_s2, v_s3, 2, 'OPEN'),
            (v_voyage_id, v_s3, v_s4, 3, 'OPEN'),
            (v_voyage_id, v_s4, v_s5, 4, 'OPEN');

        -- 4. 현장 관리자(fieldmanager, id=2)에게 인천 출발 기항지 배정
        INSERT INTO public.stop_assignments (member_id, voyage_stop_id, assigned_by)
        VALUES (v_field_manager_id, v_s1, v_assigned_by);

        -- 5. 시연용 예약 차량 11대 생성
        FOR rec IN
            SELECT * FROM (VALUES
                -- plate, res_suffix, rv_status, board_order, alight_order, vtype, len, wid, hei, wt, pool, wl_id, model_id
                -- 카메라 0(ENTRY) + LED 시연용 (RESERVED)
                ('81고5020',  '01', 'RESERVED',   1, 2, 'PASSENGER_CAR', 4800, 1850, 1450, 1600.000, 'GENERAL',   NULL::bigint, 1::bigint),
                ('05더4721',  '02', 'RESERVED',   1, 2, 'PASSENGER_CAR', 4800, 1850, 1450, 1600.000, 'GENERAL',   NULL::bigint, 1::bigint),
                ('43거2362',  '03', 'RESERVED',   1, 2, 'PASSENGER_CAR', 4800, 1850, 1450, 1600.000, 'GENERAL',   NULL::bigint, 1::bigint),
                -- 카메라 1(LOADING) / 배치 시연용 (CHECKED_IN)
                ('12루7324',  '04', 'CHECKED_IN', 1, 2, 'PASSENGER_CAR', 4800, 1850, 1450, 1600.000, 'GENERAL',   NULL::bigint, 1::bigint),
                ('12서8652',  '05', 'CHECKED_IN', 1, 2, 'PASSENGER_CAR', 4800, 1850, 1450, 1600.000, 'GENERAL',   NULL::bigint, 1::bigint),
                -- 화이트리스트 우선 선적 차량 (2027-12-15까지 유효)
                ('99테c5e2',  '06', 'CHECKED_IN', 1, 2, 'TRUCK',         5135, 1740, 1970, 2200.000, 'WHITELIST', 1::bigint,    3::bigint),
                ('85가9001',  '07', 'CHECKED_IN', 1, 3, 'TRUCK',         8660, 2420, 2660, 8500.000, 'WHITELIST', 1290::bigint, 2::bigint),
                ('85가9002',  '08', 'CHECKED_IN', 1, 4, 'TRUCK',         5135, 1740, 1970, 2400.000, 'WHITELIST', 1291::bigint, 3::bigint),
                -- 경유지 하선/신규 승선/최종 귀항 하선 시연용
                ('21가1001',  '09', 'CHECKED_IN', 2, 4, 'PASSENGER_CAR', 4845, 1835, 1455, 1550.000, 'GENERAL',   NULL::bigint, 17::bigint),
                ('22나2002',  '10', 'CHECKED_IN', 3, 5, 'PASSENGER_CAR', 3595, 1595, 1460, 1300.000, 'GENERAL',   NULL::bigint, 16::bigint),
                ('23다3003',  '11', 'CHECKED_IN', 1, 5, 'PASSENGER_CAR', 4845, 1835, 1455, 1550.000, 'GENERAL',   NULL::bigint, 17::bigint)
            ) AS t(plate, res_suffix, rv_status, board_order, alight_order, vtype, len, wid, hei, wt, pool, wl_id, model_id)
        LOOP
            v_board_id := CASE rec.board_order
                WHEN 1 THEN v_s1 WHEN 2 THEN v_s2 WHEN 3 THEN v_s3 WHEN 4 THEN v_s4 ELSE v_s5 END;
            v_alight_id := CASE rec.alight_order
                WHEN 1 THEN v_s1 WHEN 2 THEN v_s2 WHEN 3 THEN v_s3 WHEN 4 THEN v_s4 ELSE v_s5 END;

            INSERT INTO public.reservations (
                reservation_number, member_id, booker_type, voyage_id,
                boarding_stop_id, alighting_stop_id, boarding_stop_order, alighting_stop_order,
                booker_name, booker_phone, booker_email, total_amount,
                status, confirmed_at, booking_channel
            ) VALUES (
                'RW-' || v_tag || '-' || rec.res_suffix,
                NULL, 'GUEST', v_voyage_id,
                v_board_id, v_alight_id, rec.board_order, rec.alight_order,
                '시연예약_' || rec.plate, '01000000000',
                'demo-' || v_tag || '-' || rec.res_suffix || '@test.local',
                40000, 'CONFIRMED', now(), 'ONSITE'
            ) RETURNING id INTO v_res_id;

            INSERT INTO public.passengers (
                reservation_id, fare_id, name, birth_date,
                passenger_type, estimated_weight_kg, fare_amount, status,
                boarding_order, alighting_order
            ) VALUES (
                v_res_id, 1, '운전자_' || rec.plate, DATE '1990-01-01',
                'ADULT', 75.000, 10000, 'RESERVED',
                rec.board_order, rec.alight_order
            ) RETURNING id INTO v_pax_id;

            INSERT INTO public.reservation_vehicles (
                reservation_id, vehicle_id, driver_passenger_id, fare_id,
                plate_number, vehicle_type, length_mm, width_mm, height_mm,
                weight_kg, actual_weight_kg, fare_amount, status, spec_source,
                checked_in_at, voyage_id, member_id, booker_type,
                yard_state, allocated_space_pool,
                whitelist_vehicle_id, whitelist_verified_at,
                vehicle_model_id, boarding_order, alighting_order
            ) VALUES (
                v_res_id, NULL, v_pax_id, 2,
                rec.plate, rec.vtype, rec.len, rec.wid, rec.hei,
                rec.wt, CASE WHEN rec.rv_status = 'CHECKED_IN' THEN rec.wt ELSE NULL END,
                30000, rec.rv_status, 'MOCK_API',
                CASE WHEN rec.rv_status = 'CHECKED_IN' THEN now() ELSE NULL END,
                v_voyage_id, NULL, 'GUEST',
                CASE WHEN rec.rv_status = 'CHECKED_IN' THEN 'WAITING' ELSE NULL END,
                rec.pool,
                rec.wl_id, CASE WHEN rec.wl_id IS NOT NULL THEN now() ELSE NULL END,
                rec.model_id, rec.board_order, rec.alight_order
            );
        END LOOP;

        RAISE NOTICE '생성 완료: % (voyage_id=%, 인천 stop_id=%)', v_voyage_number, v_voyage_id, v_s1;
    END LOOP;
END $$;
