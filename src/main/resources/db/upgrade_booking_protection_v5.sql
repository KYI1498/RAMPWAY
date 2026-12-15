BEGIN;

-- 예약 v5 보완. 기관 화이트리스트와 고객 등록 차량의 소유권을 구분한다.
ALTER TABLE vehicles
    ALTER COLUMN member_id DROP NOT NULL,
    ADD COLUMN whitelist_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN whitelist_type VARCHAR(30),
    ADD COLUMN whitelist_organization VARCHAR(100),
    ADD COLUMN whitelist_valid_until DATE,
    ADD COLUMN expected_loaded_weight_kg NUMERIC(12,3),
    ADD CONSTRAINT vehicles_whitelist_type_ck CHECK (
        whitelist_type IN ('ESSENTIAL_CARGO','POSTAL','CONTRACT')),
    ADD CONSTRAINT vehicles_expected_loaded_weight_ck CHECK (
        expected_loaded_weight_kg > 0 AND expected_loaded_weight_kg <> 'NaN'::numeric),
    ADD CONSTRAINT vehicles_whitelist_metadata_ck CHECK (
        NOT whitelist_enabled OR (whitelist_type IS NOT NULL AND whitelist_organization IS NOT NULL
            AND btrim(whitelist_organization) <> '' AND whitelist_valid_until IS NOT NULL
            AND expected_loaded_weight_kg IS NOT NULL)),
    ADD CONSTRAINT vehicles_institution_ck CHECK (
        member_id IS NOT NULL OR (NOT is_primary AND (whitelist_enabled OR whitelist_type IS NOT NULL)));
CREATE UNIQUE INDEX vehicles_active_whitelist_plate_uq ON vehicles (upper(plate_number))
    WHERE whitelist_enabled AND deleted_at IS NULL;

-- 회원 소유 차량 FK는 보존하고 기관 차량의 참조를 별도로 기록한다.
ALTER TABLE reservation_vehicles
    ADD COLUMN whitelist_vehicle_id BIGINT REFERENCES vehicles(id),
    ADD CONSTRAINT reservation_vehicles_whitelist_reference_ck CHECK (
        whitelist_vehicle_id IS NULL OR whitelist_verified_at IS NOT NULL);

-- 도서민 자격은 운영자가 확인한 항구, 유효일, 승인 정보에서 읽는다.
ALTER TABLE members
    ADD COLUMN island_resident_verification JSONB CHECK (
        jsonb_typeof(island_resident_verification) = 'object');

ALTER TABLE voyage_segments
    ADD COLUMN protection_release_details JSONB NOT NULL DEFAULT '[]'
        CHECK (jsonb_typeof(protection_release_details) = 'array');


-- 배치 입력이 바뀐 구간에만 버전을 올린다. 모든 현장 쓰기는 구간을 번호순으로 잠근다.
CREATE FUNCTION bump_booking_placement_revision() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    booking_id BIGINT;
    route RECORD;
BEGIN
    IF TG_TABLE_NAME = 'reservations' THEN
        route := NEW;
    ELSE
        IF TG_OP = 'DELETE' THEN booking_id := OLD.reservation_id;
        ELSE booking_id := NEW.reservation_id;
        END IF;
        SELECT voyage_id, boarding_stop_order, alighting_stop_order INTO route
        FROM reservations WHERE id = booking_id;
    END IF;
    PERFORM id FROM voyage_segments
    WHERE voyage_id = route.voyage_id AND segment_order >= route.boarding_stop_order
      AND segment_order < route.alighting_stop_order ORDER BY segment_order FOR UPDATE;
    UPDATE voyage_segments SET placement_input_revision = placement_input_revision + 1
    WHERE voyage_id = route.voyage_id AND segment_order >= route.boarding_stop_order
      AND segment_order < route.alighting_stop_order;
    RETURN NULL;
END;
$$;
CREATE TRIGGER reservation_status_placement_revision
    AFTER UPDATE OF status, expires_at ON reservations FOR EACH ROW
    WHEN (OLD.status IS DISTINCT FROM NEW.status OR OLD.expires_at IS DISTINCT FROM NEW.expires_at)
    EXECUTE FUNCTION bump_booking_placement_revision();
CREATE TRIGGER reservation_vehicle_placement_revision
    AFTER INSERT OR DELETE OR UPDATE OF status, actual_weight_kg, actual_position,
        allocated_space_pool, length_mm, width_mm, height_mm, weight_kg
    ON reservation_vehicles FOR EACH ROW EXECUTE FUNCTION bump_booking_placement_revision();

-- 미사용 보호 공간을 해제할 때 같은 변경에 관리자·시각·사유 이력을 요구한다.
CREATE FUNCTION record_booking_protection_release() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    pool TEXT;
    released_at TIMESTAMPTZ;
    detail JSONB;
BEGIN
    FOR pool, released_at IN
        SELECT 'WHITELIST', NEW.whitelist_released_at
            WHERE NEW.whitelist_released_at IS DISTINCT FROM OLD.whitelist_released_at
        UNION ALL
        SELECT 'ISLAND_RESIDENT', NEW.island_resident_released_at
            WHERE NEW.island_resident_released_at IS DISTINCT FROM OLD.island_resident_released_at
    LOOP
        SELECT item INTO detail FROM jsonb_array_elements(NEW.protection_release_details) item
        WHERE item->>'pool' = pool AND (item->>'releasedAt')::timestamptz = released_at
          AND btrim(coalesce(item->>'reason', '')) <> ''
          AND EXISTS (SELECT 1 FROM members WHERE id = (item->>'releasedBy')::bigint
              AND role IN ('FIELD_MANAGER','VESSEL_MANAGER','ADMIN','SUPER_ADMIN') AND status = 'ACTIVE')
        LIMIT 1;
        IF detail IS NULL OR NOT NEW.protection_release_details @> OLD.protection_release_details THEN
            RAISE EXCEPTION 'Protection release requires actor, reason and timestamp' USING ERRCODE = '23514';
        END IF;
        NEW.placement_input_revision := GREATEST(NEW.placement_input_revision, OLD.placement_input_revision + 1);
    END LOOP;
    RETURN NEW;
END;
$$;
CREATE TRIGGER booking_protection_release
    BEFORE UPDATE OF whitelist_released_at, island_resident_released_at ON voyage_segments
    FOR EACH ROW EXECUTE FUNCTION record_booking_protection_release();


-- 기관 차량 연결은 현장 접수와 등록 번호판에 묶는다.
CREATE FUNCTION check_whitelist_booking_vehicle() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.whitelist_vehicle_id IS NULL THEN
        IF NEW.allocated_space_pool = 'WHITELIST' THEN
            RAISE EXCEPTION 'Whitelist pool requires a registered vehicle' USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM vehicles v JOIN reservations r ON r.id = NEW.reservation_id
        WHERE v.id = NEW.whitelist_vehicle_id AND upper(v.plate_number) = upper(NEW.plate_number)
          AND v.whitelist_enabled AND v.deleted_at IS NULL AND (r.booking_channel = 'ONSITE' OR v.member_id IS NULL OR v.member_id = r.member_id)
          AND v.whitelist_valid_until >= (SELECT operation_date FROM voyages WHERE id = r.voyage_id)
    ) THEN
        RAISE EXCEPTION 'Whitelist vehicle does not match onsite booking' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER reservation_vehicle_whitelist_identity
    BEFORE INSERT OR UPDATE OF whitelist_vehicle_id, whitelist_verified_at, allocated_space_pool, plate_number
    ON reservation_vehicles FOR EACH ROW EXECUTE FUNCTION check_whitelist_booking_vehicle();

-- 정책 항차에서 현재 구간 버전과 실측 중량을 확인한 안만 승인한다.
CREATE FUNCTION check_booking_placement_approval() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    current_segment RECORD;
    candidate JSONB;
BEGIN
    IF NEW.status <> 'APPROVED' OR NOT EXISTS (
        SELECT 1 FROM voyages WHERE id = NEW.voyage_id AND vehicle_space_policy_snapshot IS NOT NULL
    ) THEN RETURN NEW; END IF;

    IF TG_OP = 'INSERT' THEN
        RAISE EXCEPTION 'Save placement draft before approval' USING ERRCODE = '23514';
    END IF;

    SELECT id, placement_input_revision INTO current_segment FROM voyage_segments
    WHERE departure_stop_id = NEW.voyage_stop_id AND voyage_id = NEW.voyage_id FOR UPDATE;
    candidate := NEW.input_snapshot->'segmentRevisions';
    IF current_segment.id IS NULL OR jsonb_typeof(candidate) IS DISTINCT FROM 'array' OR NOT EXISTS (
        SELECT 1 FROM jsonb_array_elements(candidate) item
        WHERE item @> jsonb_build_object('segmentId', current_segment.id, 'revision', current_segment.placement_input_revision)
    ) THEN
        RAISE EXCEPTION 'Placement is stale for departure segment' USING ERRCODE = '23514';
    END IF;

    IF EXISTS (
        SELECT 1 FROM vehicle_placements vp JOIN reservation_vehicles rv ON rv.id = vp.reservation_vehicle_id
        WHERE vp.placement_plan_id = NEW.id AND (
            rv.actual_weight_kg IS NULL OR vp.weight_kg <> rv.actual_weight_kg OR
            rv.status IN ('CANCELLED','NO_SHOW','UNLOADED')
        )
    ) OR EXISTS (
        SELECT 1 FROM reservation_vehicles rv JOIN reservations r ON r.id = rv.reservation_id
        JOIN voyage_segments s ON s.id = current_segment.id AND s.voyage_id = r.voyage_id
        WHERE r.boarding_stop_order <= s.segment_order AND s.segment_order < r.alighting_stop_order
          AND rv.status IN ('CHECKED_IN','LOADED') AND NOT EXISTS (
              SELECT 1 FROM vehicle_placements vp WHERE vp.placement_plan_id = NEW.id
              AND vp.reservation_vehicle_id = rv.id)
    ) THEN
        RAISE EXCEPTION 'Placement must include checked-in vehicles and measured weights' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER booking_placement_approval
    BEFORE INSERT OR UPDATE OF status ON placement_plans FOR EACH ROW
    EXECUTE FUNCTION check_booking_placement_approval();


-- 첫 출항 예정일의 한국 시각 00:00을 항차 마감으로 저장한다.
UPDATE voyages SET online_booking_closes_at =
    date_trunc('day', scheduled_departure_at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul'
WHERE online_booking_closes_at IS DISTINCT FROM
    (date_trunc('day', scheduled_departure_at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul');
CREATE FUNCTION set_booking_online_deadline() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    NEW.online_booking_closes_at :=
        date_trunc('day', NEW.scheduled_departure_at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul';
    RETURN NEW;
END;
$$;
CREATE TRIGGER booking_online_deadline
    BEFORE INSERT OR UPDATE OF scheduled_departure_at, online_booking_closes_at ON voyages
    FOR EACH ROW EXECUTE FUNCTION set_booking_online_deadline();


ALTER TABLE voyages ADD CONSTRAINT voyages_protection_weight_shape_ck CHECK (
    vehicle_space_policy_snapshot IS NULL OR (
        (NOT vehicle_space_policy_snapshot ? 'whitelistReservedWeightKg' OR
            CASE WHEN jsonb_typeof(vehicle_space_policy_snapshot->'whitelistReservedWeightKg') = 'number'
            THEN (vehicle_space_policy_snapshot->>'whitelistReservedWeightKg')::numeric >= 0 ELSE FALSE END)
        AND (NOT vehicle_space_policy_snapshot ? 'islandResidentReservedWeightKg' OR
            CASE WHEN jsonb_typeof(vehicle_space_policy_snapshot->'islandResidentReservedWeightKg') = 'number'
            THEN (vehicle_space_policy_snapshot->>'islandResidentReservedWeightKg')::numeric >= 0 ELSE FALSE END)
    )
);

-- 기존 승인 정보와 진행 중인 신청을 분리해 갱신 심사 중에도 기존 자격을 유지한다.
ALTER TABLE members ADD COLUMN island_resident_application JSONB
    CHECK (jsonb_typeof(island_resident_application) = 'object'
        AND island_resident_application ?& ARRAY['applicationId','portId','status','submittedAt']
        AND (island_resident_application->>'status') IN ('PENDING','APPROVED','REJECTED'));
CREATE INDEX members_resident_pending_ix
    ON members ((island_resident_application->>'submittedAt'), id)
    WHERE island_resident_application->>'status' = 'PENDING';

-- 관리자 백엔드가 확인한 결과를 신청 상태와 예약 자격에 원자적으로 기록한다.
CREATE FUNCTION decide_island_resident_application(
    target_id BIGINT, application_id UUID, reviewer_id BIGINT,
    decision TEXT, valid_until DATE, rejection_reason TEXT
) RETURNS BOOLEAN LANGUAGE plpgsql AS $$
DECLARE
    reviewed_at TIMESTAMPTZ := clock_timestamp();
BEGIN
    IF decision IS NULL OR decision NOT IN ('APPROVED','REJECTED') OR NOT EXISTS (
        SELECT 1 FROM members WHERE id = reviewer_id AND status = 'ACTIVE'
            AND deleted_at IS NULL AND role IN ('ADMIN','SUPER_ADMIN')
    ) OR target_id = reviewer_id THEN
        RAISE EXCEPTION 'Invalid resident review' USING ERRCODE = '23514';
    END IF;
    IF (decision = 'APPROVED' AND (valid_until IS NULL
        OR valid_until < (reviewed_at AT TIME ZONE 'Asia/Seoul')::date OR rejection_reason IS NOT NULL))
        OR (decision = 'REJECTED' AND (valid_until IS NOT NULL
            OR length(btrim(coalesce(rejection_reason,''))) NOT BETWEEN 1 AND 300)) THEN
        RAISE EXCEPTION 'Invalid resident review data' USING ERRCODE = '23514';
    END IF;
    UPDATE members
    SET island_resident_application = island_resident_application || jsonb_strip_nulls(jsonb_build_object(
            'status', decision, 'reviewedBy', reviewer_id, 'reviewedAt', reviewed_at,
            'rejectionReason', rejection_reason)),
        island_resident_verification = CASE WHEN decision = 'APPROVED'
            THEN jsonb_build_object('portId', (island_resident_application->>'portId')::bigint,
                'verifiedBy', reviewer_id, 'verifiedAt', reviewed_at, 'validUntil', valid_until)
            ELSE island_resident_verification END
    WHERE id = target_id AND status = 'ACTIVE' AND deleted_at IS NULL AND role = 'USER'
        AND island_resident_application->>'status' = 'PENDING'
        AND island_resident_application->>'applicationId' = application_id::text
        AND (decision = 'REJECTED' OR EXISTS (SELECT 1 FROM ports
            WHERE id = (island_resident_application->>'portId')::bigint AND status = 'ACTIVE'));
    RETURN FOUND;
END;
$$;

-- V6.1 차량 그룹은 모델명과 서버가 관리하는 모델 중량을 기준으로 판정한다.
CREATE FUNCTION booking_vehicle_group(kind TEXT, maximum_weight NUMERIC, model_name TEXT)
RETURNS TEXT LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE
        WHEN model_name ~* '(탱크로리|tank[ -]?(lorry|truck)|tanker)' THEN 'TANKER'
        WHEN model_name ~* '(믹서|레미콘|mixer)' THEN 'MIXER'
        WHEN kind = 'BUS' OR model_name ~* '(펌프|덤프|포크레인|굴착기|트레일러|pump[ -]?truck|dump[ -]?truck|excavator|trailer)'
            OR (kind = 'TRUCK' AND (maximum_weight >= 18000 OR model_name ~* '(^|[^0-9])(18|25)[[:space:]]*(톤|(tons?|t)([^[:alnum:]]|$))'))
            THEN 'LARGE'
        WHEN model_name ~* '(트랙터|tractor)' OR (kind = 'TRUCK' AND (maximum_weight = 5000
            OR model_name ~* '(^|[^0-9])5[[:space:]]*(톤|(tons?|t)([^[:alnum:]]|$))')) THEN 'MEDIUM'
        ELSE 'GENERAL'
    END;
$$;

-- 이미 해당 구간에 실린 그룹별 대수에 신규 차량을 더해 검사한다.
CREATE FUNCTION booking_vehicle_group_limit_reached(
    candidate TEXT, medium_count BIGINT, large_count BIGINT, mixer_count BIGINT, tanker_count BIGINT
) RETURNS BOOLEAN LANGUAGE sql IMMUTABLE AS $$
    SELECT CASE candidate
        WHEN 'MEDIUM' THEN medium_count >= 12
        WHEN 'MIXER' THEN mixer_count >= 4
        WHEN 'LARGE' THEN large_count + tanker_count >= 2
        WHEN 'TANKER' THEN CASE WHEN large_count = 0 THEN tanker_count >= 3
                                ELSE large_count + tanker_count >= 2 END
        ELSE FALSE
    END;
$$;

CREATE FUNCTION enforce_booking_large_vehicle_limit() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    route RECORD;
    model RECORD;
    candidate TEXT;
BEGIN
    IF NEW.status IN ('CANCELLED','NO_SHOW','UNLOADED') THEN RETURN NEW; END IF;
    IF TG_OP = 'UPDATE' AND OLD.status NOT IN ('CANCELLED','NO_SHOW','UNLOADED')
        AND OLD.vehicle_type = NEW.vehicle_type AND OLD.weight_kg = NEW.weight_kg
        AND OLD.vehicle_id IS NOT DISTINCT FROM NEW.vehicle_id
        AND OLD.whitelist_vehicle_id IS NOT DISTINCT FROM NEW.whitelist_vehicle_id THEN RETURN NEW; END IF;
    SELECT r.*, v.id as model_id INTO route
    FROM reservations r
    LEFT JOIN vehicles registered ON registered.id = coalesce(NEW.whitelist_vehicle_id,NEW.vehicle_id)
    LEFT JOIN vehicle_models v ON v.id = coalesce(case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
        then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
    WHERE r.id = NEW.reservation_id;
    SELECT max_weight_kg, model_name INTO model FROM vehicle_models WHERE id = route.model_id;
    candidate := booking_vehicle_group(NEW.vehicle_type, coalesce(model.max_weight_kg,NEW.weight_kg),model.model_name);
    IF candidate = 'GENERAL' THEN RETURN NEW; END IF;
    PERFORM id FROM voyage_segments WHERE voyage_id = route.voyage_id
      AND route.boarding_stop_order <= segment_order AND segment_order < route.alighting_stop_order
      ORDER BY segment_order FOR UPDATE;
    IF EXISTS (
        SELECT 1 FROM voyage_segments s
        JOIN reservations r ON r.voyage_id = s.voyage_id AND r.boarding_stop_order <= s.segment_order
            AND s.segment_order < r.alighting_stop_order
        JOIN reservation_vehicles rv ON rv.reservation_id = r.id AND rv.id <> NEW.id
        LEFT JOIN vehicles registered ON registered.id = coalesce(rv.whitelist_vehicle_id,rv.vehicle_id)
        LEFT JOIN vehicle_models vm ON vm.id = coalesce(case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
            then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
        CROSS JOIN LATERAL (SELECT booking_vehicle_group(rv.vehicle_type,
            coalesce(vm.max_weight_kg,rv.weight_kg),vm.model_name) AS group_code) g
        WHERE s.voyage_id = route.voyage_id AND route.boarding_stop_order <= s.segment_order
          AND s.segment_order < route.alighting_stop_order AND rv.status NOT IN ('CANCELLED','NO_SHOW','UNLOADED')
          AND (r.status IN ('CONFIRMED','PARTIALLY_CANCELLED') OR (r.status = 'PENDING' AND
             (r.expires_at > clock_timestamp() OR EXISTS (SELECT 1 FROM payments p
               WHERE p.reservation_id = coalesce(r.round_trip_root_id,r.id) AND p.status = 'PENDING'
                 AND p.payment_key IS NOT NULL))))
        GROUP BY s.id HAVING booking_vehicle_group_limit_reached(candidate,
            count(*) FILTER (WHERE g.group_code = 'MEDIUM'), count(*) FILTER (WHERE g.group_code = 'LARGE'),
            count(*) FILTER (WHERE g.group_code = 'MIXER'), count(*) FILTER (WHERE g.group_code = 'TANKER'))
    ) THEN RAISE EXCEPTION 'Vehicle group segment limit reached' USING ERRCODE = '23514'; END IF;
    RETURN NEW;
END;
$$;
CREATE TRIGGER reservation_vehicle_large_segment_limit
    BEFORE INSERT OR UPDATE OF status, vehicle_type, weight_kg, vehicle_id, whitelist_vehicle_id
    ON reservation_vehicles FOR EACH ROW EXECUTE FUNCTION enforce_booking_large_vehicle_limit();

-- 온라인 증빙은 별도 키로 암호화해 회원 행에 저장하고 신청의 메타데이터와 연결한다.
ALTER TABLE members ADD COLUMN island_resident_evidence BYTEA;
COMMIT;
