\set ON_ERROR_STOP on
BEGIN;
-- TEST DATABASE ONLY. Existing public RampWay tables are replaced.
DROP TABLE IF EXISTS public.access_audits, public.attachments, public.faqs, public.fares, public.guest_booking_sessions, public.guest_email_challenges, public.member_consents, public.members, public.notices, public.passenger_events, public.passengers, public.payments, public.placement_jobs, public.placement_plans, public.plate_logs, public.ports, public.refresh_sessions, public.refunds, public.reservation_vehicles, public.reservations, public.resources, public.stop_assignments, public.unplaced_vehicles, public.vehicle_events, public.vehicle_models, public.vehicle_placements, public.vehicles, public.vessel_assignments, public.vessel_decks, public.vessels, public.voyage_segments, public.voyage_stops, public.voyages RESTRICT;
DROP FUNCTION IF EXISTS public.booking_vehicle_change_in_progress(voyage bigint, from_order integer, to_order integer) RESTRICT;
DROP FUNCTION IF EXISTS public.booking_vehicle_group(kind text, maximum_weight numeric, model_name text) RESTRICT;
DROP FUNCTION IF EXISTS public.booking_vehicle_group_limit_reached(candidate text, medium_count bigint, large_count bigint, mixer_count bigint, tanker_count bigint) RESTRICT;
DROP FUNCTION IF EXISTS public.bump_booking_placement_revision() RESTRICT;
DROP FUNCTION IF EXISTS public.check_booking_placement_approval() RESTRICT;
DROP FUNCTION IF EXISTS public.check_whitelist_booking_vehicle() RESTRICT;
DROP FUNCTION IF EXISTS public.decide_island_resident_application(target_id bigint, application_id uuid, reviewer_id bigint, decision text, valid_until date, rejection_reason text) RESTRICT;
DROP FUNCTION IF EXISTS public.enforce_booking_large_vehicle_limit() RESTRICT;
DROP FUNCTION IF EXISTS public.guard_booking_vehicle_change_space() RESTRICT;
DROP FUNCTION IF EXISTS public.record_booking_protection_release() RESTRICT;
DROP FUNCTION IF EXISTS public.set_booking_online_deadline() RESTRICT;
--
-- PostgreSQL database dump
--


-- Dumped from database version 18.6
-- Dumped by pg_dump version 18.6

SET statement_timeout = 0;
SET lock_timeout = 0;
SET idle_in_transaction_session_timeout = 0;
SET transaction_timeout = 0;
SET client_encoding = 'UTF8';
SET standard_conforming_strings = on;
SELECT pg_catalog.set_config('search_path', '', false);
SET check_function_bodies = false;
SET xmloption = content;
SET client_min_messages = warning;
SET row_security = off;

--
-- Name: backup_20261217; Type: SCHEMA; Schema: -; Owner: -
--




--
-- Name: pgcrypto; Type: EXTENSION; Schema: -; Owner: -
--

CREATE EXTENSION IF NOT EXISTS pgcrypto WITH SCHEMA public;


--
-- Name: EXTENSION pgcrypto; Type: COMMENT; Schema: -; Owner: -
--

COMMENT ON EXTENSION pgcrypto IS 'cryptographic functions';


--
-- Name: booking_vehicle_change_in_progress(bigint, integer, integer); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.booking_vehicle_change_in_progress(voyage bigint, from_order integer, to_order integer) RETURNS boolean
    LANGUAGE sql
    AS $$
    SELECT EXISTS (
        SELECT 1 FROM reservations r
        CROSS JOIN LATERAL (SELECT r.change_details->'passengerAdditions'
           ->(r.change_details->>'activePassengerAddition') AS draft) d
        WHERE r.status = 'CONFIRMED' AND (
            (r.voyage_id = voyage AND r.boarding_stop_order < to_order AND r.alighting_stop_order > from_order
              AND (d.draft->>'kind' = 'VEHICLE' OR d.draft ? 'holdVehicleWeightKg'))
            OR (d.draft->>'kind' = 'SCHEDULE' AND d.draft ? 'holdVehicleWeightKg'
                AND (d.draft->'input'->>'voyageId')::bigint = voyage
                AND (d.draft->>'fromOrder')::int < to_order AND (d.draft->>'toOrder')::int > from_order)
            OR (d.draft->>'kind' = 'SCHEDULE_ROUND' AND EXISTS (
                SELECT 1 FROM jsonb_array_elements(d.draft->'moves') leg
                WHERE leg ? 'holdVehicleWeightKg' AND (
                    ((leg->>'sourceVoyageId')::bigint = voyage AND (leg->>'sourceFrom')::int < to_order
                        AND (leg->>'sourceTo')::int > from_order)
                    OR ((leg->>'voyageId')::bigint = voyage AND (leg->>'fromOrder')::int < to_order
                        AND (leg->>'toOrder')::int > from_order)
                )))
          )
          AND d.draft->>'status' = 'PENDING_PAYMENT'
          AND ((d.draft->>'expiresAt')::timestamptz > clock_timestamp() OR EXISTS (
              SELECT 1 FROM payments p WHERE p.reservation_id = r.id
                AND p.idempotency_key = concat('change:',r.id,':',d.draft->>'id')
                AND p.status = 'PENDING' AND p.payment_key IS NOT NULL))
    );
$$;


--
-- Name: booking_vehicle_group(text, numeric, text); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.booking_vehicle_group(kind text, maximum_weight numeric, model_name text) RETURNS text
    LANGUAGE sql IMMUTABLE
    AS $_$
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
$_$;


--
-- Name: booking_vehicle_group_limit_reached(text, bigint, bigint, bigint, bigint); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.booking_vehicle_group_limit_reached(candidate text, medium_count bigint, large_count bigint, mixer_count bigint, tanker_count bigint) RETURNS boolean
    LANGUAGE sql IMMUTABLE
    AS $$
    SELECT CASE candidate
        WHEN 'MEDIUM' THEN medium_count >= 12
        WHEN 'MIXER' THEN mixer_count >= 4
        WHEN 'LARGE' THEN large_count + tanker_count >= 2
        WHEN 'TANKER' THEN CASE WHEN large_count = 0 THEN tanker_count >= 3
                                ELSE large_count + tanker_count >= 2 END
        ELSE FALSE
    END;
$$;


--
-- Name: bump_booking_placement_revision(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.bump_booking_placement_revision() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: check_booking_placement_approval(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.check_booking_placement_approval() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: check_whitelist_booking_vehicle(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.check_whitelist_booking_vehicle() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: decide_island_resident_application(bigint, uuid, bigint, text, date, text); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.decide_island_resident_application(target_id bigint, application_id uuid, reviewer_id bigint, decision text, valid_until date, rejection_reason text) RETURNS boolean
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: enforce_booking_large_vehicle_limit(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.enforce_booking_large_vehicle_limit() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: guard_booking_vehicle_change_space(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.guard_booking_vehicle_change_space() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
DECLARE
    route RECORD;
BEGIN
    IF NEW.status IN ('CANCELLED','NO_SHOW','UNLOADED') THEN RETURN NEW; END IF;
    SELECT voyage_id, boarding_stop_order, alighting_stop_order INTO route
    FROM reservations WHERE id = NEW.reservation_id;
    PERFORM id FROM voyage_segments
    WHERE voyage_id = route.voyage_id AND segment_order >= route.boarding_stop_order
       AND segment_order < route.alighting_stop_order ORDER BY segment_order FOR UPDATE;
    IF booking_vehicle_change_in_progress(route.voyage_id, route.boarding_stop_order, route.alighting_stop_order)
        THEN RAISE EXCEPTION 'Vehicle replacement payment is pending'
            USING ERRCODE = '23514', CONSTRAINT = 'booking_vehicle_change_space_hold'; END IF;
    RETURN NEW;
END;
$$;


--
-- Name: record_booking_protection_release(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.record_booking_protection_release() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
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


--
-- Name: set_booking_online_deadline(); Type: FUNCTION; Schema: public; Owner: -
--

CREATE FUNCTION public.set_booking_online_deadline() RETURNS trigger
    LANGUAGE plpgsql
    AS $$
BEGIN
    NEW.online_booking_closes_at :=
        date_trunc('day', NEW.scheduled_departure_at AT TIME ZONE 'Asia/Seoul') AT TIME ZONE 'Asia/Seoul';
    RETURN NEW;
END;
$$;


SET default_tablespace = '';

SET default_table_access_method = heap;

--
-- Name: guest_email_challenges; Type: TABLE; Schema: backup_20261217; Owner: -
--




--
-- Name: reservation_vehicles; Type: TABLE; Schema: backup_20261217; Owner: -
--




--
-- Name: reservations; Type: TABLE; Schema: backup_20261217; Owner: -
--




--
-- Name: voyage_segments; Type: TABLE; Schema: backup_20261217; Owner: -
--




--
-- Name: voyages; Type: TABLE; Schema: backup_20261217; Owner: -
--




--
-- Name: access_audits; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.access_audits (
    id bigint NOT NULL,
    actor_id bigint NOT NULL,
    target_member_id bigint NOT NULL,
    action character varying(30) NOT NULL,
    before_value jsonb DEFAULT '{}'::jsonb NOT NULL,
    after_value jsonb DEFAULT '{}'::jsonb NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT access_audits_action_check CHECK (((action)::text = ANY ((ARRAY['ROLE_CHANGED'::character varying, 'STATUS_CHANGED'::character varying, 'VESSEL_ASSIGNED'::character varying, 'VESSEL_UNASSIGNED'::character varying, 'STOP_ASSIGNED'::character varying, 'STOP_UNASSIGNED'::character varying])::text[]))),
    CONSTRAINT access_audits_check CHECK (((jsonb_typeof(before_value) = 'object'::text) AND (jsonb_typeof(after_value) = 'object'::text)))
);


--
-- Name: access_audits_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.access_audits ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.access_audits_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: attachments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.attachments (
    id bigint NOT NULL,
    uploader_id bigint NOT NULL,
    notice_id bigint,
    resource_id bigint,
    original_name character varying(255) NOT NULL,
    stored_name character varying(255) NOT NULL,
    storage_path text NOT NULL,
    mime_type character varying(100) NOT NULL,
    file_size bigint NOT NULL,
    download_count bigint DEFAULT 0 NOT NULL,
    display_order integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    deleted_at timestamp with time zone,
    CONSTRAINT attachments_check CHECK ((num_nonnulls(notice_id, resource_id) = 1)),
    CONSTRAINT attachments_check1 CHECK (((file_size > 0) AND (display_order >= 0))),
    CONSTRAINT attachments_download_count_check CHECK ((download_count >= 0))
);


--
-- Name: attachments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.attachments ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.attachments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: faqs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.faqs (
    id bigint NOT NULL,
    author_id bigint NOT NULL,
    category character varying(30) NOT NULL,
    question character varying(255) NOT NULL,
    answer text NOT NULL,
    display_order integer DEFAULT 0 NOT NULL,
    is_active boolean DEFAULT true NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deleted_at timestamp with time zone,
    CONSTRAINT faqs_display_order_check CHECK ((display_order >= 0))
);


--
-- Name: faqs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.faqs ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.faqs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: fares; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.fares (
    id bigint NOT NULL,
    departure_port_id bigint NOT NULL,
    arrival_port_id bigint NOT NULL,
    fare_type character varying(20) NOT NULL,
    category character varying(30) NOT NULL,
    amount bigint NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    CONSTRAINT fares_check CHECK (((departure_port_id <> arrival_port_id) AND (amount >= 0))),
    CONSTRAINT fares_check1 CHECK ((((fare_type)::text = ANY ((ARRAY['PASSENGER'::character varying, 'VEHICLE'::character varying])::text[])) AND ((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'INACTIVE'::character varying])::text[])))),
    CONSTRAINT fares_check2 CHECK (((((fare_type)::text = 'PASSENGER'::text) AND ((category)::text = ANY ((ARRAY['ADULT'::character varying, 'CHILD'::character varying, 'INFANT'::character varying, 'SENIOR'::character varying])::text[]))) OR (((fare_type)::text = 'VEHICLE'::text) AND ((category)::text = ANY ((ARRAY['PASSENGER_CAR'::character varying, 'SUV'::character varying, 'VAN'::character varying, 'TRUCK'::character varying, 'BUS'::character varying, 'MOTORCYCLE'::character varying, 'OTHER'::character varying])::text[])))))
);


--
-- Name: fares_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.fares ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.fares_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: guest_booking_sessions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.guest_booking_sessions (
    id bigint NOT NULL,
    email_challenge_id uuid NOT NULL,
    purpose character varying(10) NOT NULL,
    email character varying(255) NOT NULL,
    reservation_id bigint,
    booker_type character varying(10) GENERATED ALWAYS AS ('GUEST'::character varying(10)) STORED,
    token_hash character varying(255) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    revoked_at timestamp with time zone,
    CONSTRAINT guest_booking_sessions_check CHECK ((((purpose)::text = 'MANAGE'::text) = (reservation_id IS NOT NULL))),
    CONSTRAINT guest_booking_sessions_check1 CHECK (((expires_at > created_at) AND (expires_at <= (created_at + '00:20:00'::interval)))),
    CONSTRAINT guest_booking_sessions_check2 CHECK (((consumed_at IS NULL) OR (((purpose)::text = 'CREATE'::text) AND (consumed_at >= created_at) AND (consumed_at < expires_at)))),
    CONSTRAINT guest_booking_sessions_check3 CHECK (((revoked_at IS NULL) OR (revoked_at >= created_at))),
    CONSTRAINT guest_booking_sessions_email_check CHECK (((btrim((email)::text) <> ''::text) AND ((email)::text = lower(btrim((email)::text))))),
    CONSTRAINT guest_booking_sessions_purpose_check CHECK (((purpose)::text = ANY ((ARRAY['CREATE'::character varying, 'MANAGE'::character varying])::text[]))),
    CONSTRAINT guest_booking_sessions_token_hash_check CHECK ((btrim((token_hash)::text) <> ''::text))
);


--
-- Name: guest_booking_sessions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.guest_booking_sessions ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.guest_booking_sessions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: guest_email_challenges; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.guest_email_challenges (
    id uuid NOT NULL,
    purpose character varying(12) NOT NULL,
    member_id bigint,
    email character varying(255) NOT NULL,
    reservation_id bigint,
    booker_type character varying(10) GENERATED ALWAYS AS ('GUEST'::character varying(10)) STORED,
    code_mac character varying(255) NOT NULL,
    failed_attempts integer DEFAULT 0 NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    consumed_at timestamp with time zone,
    revoked_at timestamp with time zone,
    signup_verified_at timestamp with time zone,
    resend_count integer DEFAULT 0 NOT NULL,
    CONSTRAINT guest_email_challenges_check CHECK ((((purpose)::text = 'EMAIL_CHANGE'::text) = (member_id IS NOT NULL))),
    CONSTRAINT guest_email_challenges_check1 CHECK ((((purpose)::text = 'MANAGE'::text) = (reservation_id IS NOT NULL))),
    CONSTRAINT guest_email_challenges_check2 CHECK (((expires_at > created_at) AND (expires_at <= (created_at + '00:05:00'::interval)))),
    CONSTRAINT guest_email_challenges_check3 CHECK (((consumed_at IS NULL) OR ((consumed_at >= created_at) AND (consumed_at < expires_at) AND (failed_attempts < 5)))),
    CONSTRAINT guest_email_challenges_check4 CHECK (((revoked_at IS NULL) OR (revoked_at >= created_at))),
    CONSTRAINT guest_email_challenges_code_mac_check CHECK ((btrim((code_mac)::text) <> ''::text)),
    CONSTRAINT guest_email_challenges_email_check CHECK (((btrim((email)::text) <> ''::text) AND ((email)::text = lower(btrim((email)::text))))),
    CONSTRAINT guest_email_challenges_failed_attempts_check CHECK (((failed_attempts >= 0) AND (failed_attempts <= 5))),
    CONSTRAINT guest_email_challenges_purpose_check CHECK (((purpose)::text = ANY ((ARRAY['CREATE'::character varying, 'MANAGE'::character varying, 'SIGNUP'::character varying, 'EMAIL_CHANGE'::character varying])::text[])))
);


--
-- Name: member_consents; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.member_consents (
    member_id bigint NOT NULL,
    document_type character varying(20) NOT NULL,
    document_version character varying(50) NOT NULL,
    agreed_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT member_consents_document_type_check CHECK (((document_type)::text = ANY ((ARRAY['TERMS'::character varying, 'PRIVACY'::character varying])::text[]))),
    CONSTRAINT member_consents_document_version_check CHECK ((btrim((document_version)::text) <> ''::text))
);


--
-- Name: members; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.members (
    id bigint NOT NULL,
    login_id character varying(50) NOT NULL,
    password_hash character varying(255) NOT NULL,
    name character varying(50) NOT NULL,
    birth_date date,
    gender character varying(20),
    email character varying(255) NOT NULL,
    phone_number character varying(20),
    role character varying(20) DEFAULT 'USER'::character varying NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    last_login_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deleted_at timestamp with time zone,
    email_verified_at timestamp with time zone,
    personal_data_purged_at timestamp with time zone,
    login_id_mail_requested_at timestamp with time zone,
    password_reset_requested_at timestamp with time zone,
    password_reset_token_hash character varying(255),
    google_subject character varying(255),
    inquiries jsonb DEFAULT '[]'::jsonb NOT NULL,
    notifications jsonb DEFAULT '[]'::jsonb NOT NULL,
    naver_subject character varying(255),
    kakao_subject character varying(255),
    island_resident_verification jsonb,
    island_resident_application jsonb,
    island_resident_evidence bytea,
    CONSTRAINT members_check CHECK ((((status)::text = 'WITHDRAWN'::text) = (deleted_at IS NOT NULL))),
    CONSTRAINT members_check1 CHECK (((btrim((login_id)::text) <> ''::text) AND (btrim((email)::text) <> ''::text) AND (btrim((name)::text) <> ''::text) AND (btrim((phone_number)::text) <> ''::text) AND (btrim((password_hash)::text) <> ''::text))),
    CONSTRAINT members_inquiries_check CHECK ((jsonb_typeof(inquiries) = 'array'::text)),
    CONSTRAINT members_island_resident_application_check CHECK (((jsonb_typeof(island_resident_application) = 'object'::text) AND (island_resident_application ?& ARRAY['applicationId'::text, 'portId'::text, 'status'::text, 'submittedAt'::text]) AND ((island_resident_application ->> 'status'::text) = ANY (ARRAY['PENDING'::text, 'APPROVED'::text, 'REJECTED'::text])))),
    CONSTRAINT members_island_resident_verification_check CHECK ((jsonb_typeof(island_resident_verification) = 'object'::text)),
    CONSTRAINT members_notifications_check CHECK ((jsonb_typeof(notifications) = 'array'::text)),
    CONSTRAINT members_phone_or_social_ck CHECK (((phone_number IS NOT NULL) OR (google_subject IS NOT NULL) OR (naver_subject IS NOT NULL) OR (kakao_subject IS NOT NULL))),
    CONSTRAINT members_role_check CHECK (((role)::text = ANY ((ARRAY['USER'::character varying, 'FIELD_MANAGER'::character varying, 'VESSEL_MANAGER'::character varying, 'ADMIN'::character varying, 'SUPER_ADMIN'::character varying])::text[]))),
    CONSTRAINT members_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'SUSPENDED'::character varying, 'WITHDRAWN'::character varying])::text[])))
);


--
-- Name: members_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.members ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.members_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: notices; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.notices (
    id bigint NOT NULL,
    author_id bigint NOT NULL,
    voyage_id bigint,
    category character varying(30) DEFAULT 'GENERAL'::character varying NOT NULL,
    title character varying(200) NOT NULL,
    content text NOT NULL,
    is_pinned boolean DEFAULT false NOT NULL,
    view_count integer DEFAULT 0 NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    published_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deleted_at timestamp with time zone,
    CONSTRAINT notices_check CHECK ((((status)::text <> 'PUBLISHED'::text) OR (published_at IS NOT NULL))),
    CONSTRAINT notices_status_check CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PUBLISHED'::character varying, 'HIDDEN'::character varying])::text[]))),
    CONSTRAINT notices_view_count_check CHECK ((view_count >= 0))
);


--
-- Name: notices_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.notices ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.notices_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: passenger_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.passenger_events (
    id bigint NOT NULL,
    passenger_id bigint NOT NULL,
    reservation_id bigint NOT NULL,
    voyage_stop_id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    actor_id bigint NOT NULL,
    event_type character varying(20) NOT NULL,
    occurred_at timestamp with time zone DEFAULT now() NOT NULL,
    CONSTRAINT passenger_events_event_type_check CHECK (((event_type)::text = ANY ((ARRAY['BOARD'::character varying, 'ALIGHT'::character varying])::text[])))
);


--
-- Name: passenger_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.passenger_events ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.passenger_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: passengers; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.passengers (
    id bigint NOT NULL,
    reservation_id bigint NOT NULL,
    fare_id bigint NOT NULL,
    name character varying(50) NOT NULL,
    birth_date date NOT NULL,
    gender character varying(20),
    phone_number character varying(20),
    nationality character varying(50),
    passenger_type character varying(20) NOT NULL,
    estimated_weight_kg numeric(12,3) NOT NULL,
    fare_amount bigint NOT NULL,
    ticket_number character varying(50),
    status character varying(20) DEFAULT 'RESERVED'::character varying NOT NULL,
    boarded_at timestamp with time zone,
    alighted_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    CONSTRAINT passengers_check CHECK (((estimated_weight_kg > (0)::numeric) AND (fare_amount >= 0))),
    CONSTRAINT passengers_check1 CHECK ((((status)::text <> ALL ((ARRAY['BOARDED'::character varying, 'ALIGHTED'::character varying])::text[])) OR (boarded_at IS NOT NULL))),
    CONSTRAINT passengers_check2 CHECK ((((status)::text <> 'ALIGHTED'::text) OR (alighted_at IS NOT NULL))),
    CONSTRAINT passengers_check3 CHECK (((alighted_at IS NULL) OR ((boarded_at IS NOT NULL) AND (alighted_at >= boarded_at)))),
    CONSTRAINT passengers_estimated_weight_kg_check CHECK ((estimated_weight_kg <> 'NaN'::numeric)),
    CONSTRAINT passengers_passenger_type_check CHECK (((passenger_type)::text = ANY ((ARRAY['ADULT'::character varying, 'CHILD'::character varying, 'INFANT'::character varying, 'SENIOR'::character varying])::text[]))),
    CONSTRAINT passengers_status_check CHECK (((status)::text = ANY ((ARRAY['RESERVED'::character varying, 'BOARDED'::character varying, 'ALIGHTED'::character varying, 'CANCELLED'::character varying, 'NO_SHOW'::character varying])::text[])))
);


--
-- Name: passengers_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.passengers ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.passengers_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: payments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.payments (
    id bigint NOT NULL,
    reservation_id bigint NOT NULL,
    order_number character varying(100) NOT NULL,
    payment_key character varying(255),
    provider character varying(30),
    payment_method character varying(30),
    amount bigint NOT NULL,
    status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    failure_reason text,
    requested_at timestamp with time zone DEFAULT now() NOT NULL,
    paid_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    purpose character varying(20) DEFAULT 'INITIAL'::character varying NOT NULL,
    idempotency_key character varying(100),
    CONSTRAINT payments_amount_check CHECK ((amount > 0)),
    CONSTRAINT payments_check CHECK ((((status)::text <> ALL ((ARRAY['PAID'::character varying, 'PARTIALLY_REFUNDED'::character varying, 'REFUNDED'::character varying])::text[])) OR ((paid_at IS NOT NULL) AND (payment_key IS NOT NULL)))),
    CONSTRAINT payments_check1 CHECK ((paid_at >= requested_at)),
    CONSTRAINT payments_purpose_check CHECK (((purpose)::text = ANY ((ARRAY['INITIAL'::character varying, 'ADDITIONAL'::character varying])::text[]))),
    CONSTRAINT payments_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'PAID'::character varying, 'FAILED'::character varying, 'PARTIALLY_REFUNDED'::character varying, 'REFUNDED'::character varying, 'CANCELLED'::character varying])::text[])))
);


--
-- Name: payments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.payments ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.payments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: placement_jobs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.placement_jobs (
    id bigint NOT NULL,
    voyage_stop_id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    previous_plan_id bigint,
    requested_by bigint,
    status character varying(20) DEFAULT 'QUEUED'::character varying NOT NULL,
    input_snapshot jsonb NOT NULL,
    rules_version character varying(50) NOT NULL,
    error_code character varying(50),
    requested_at timestamp with time zone DEFAULT now() NOT NULL,
    started_at timestamp with time zone,
    finished_at timestamp with time zone,
    execution_mode character varying(20) DEFAULT 'FINAL'::character varying NOT NULL,
    request_source character varying(10) DEFAULT 'STAFF'::character varying NOT NULL,
    request_key character varying(120),
    CONSTRAINT placement_jobs_check CHECK (((started_at >= requested_at) AND (finished_at >= requested_at) AND (finished_at >= started_at))),
    CONSTRAINT placement_jobs_check1 CHECK ((((status)::text <> 'RUNNING'::text) OR (started_at IS NOT NULL))),
    CONSTRAINT placement_jobs_check2 CHECK ((((status)::text = ANY ((ARRAY['SUCCEEDED'::character varying, 'FAILED'::character varying, 'CANCELLED'::character varying])::text[])) = (finished_at IS NOT NULL))),
    CONSTRAINT placement_jobs_execution_mode_check CHECK (((execution_mode)::text = ANY ((ARRAY['VIRTUAL'::character varying, 'FINAL'::character varying, 'REARRANGEMENT'::character varying])::text[]))),
    CONSTRAINT placement_jobs_input_snapshot_check CHECK ((jsonb_typeof(input_snapshot) = 'object'::text)),
    CONSTRAINT placement_jobs_request_source_ck CHECK (((((request_source)::text = 'STAFF'::text) AND (requested_by IS NOT NULL)) OR (((request_source)::text = 'SYSTEM'::text) AND (requested_by IS NULL) AND ((execution_mode)::text = 'FINAL'::text) AND (request_key IS NOT NULL) AND (btrim((request_key)::text) <> ''::text)))),
    CONSTRAINT placement_jobs_status_check CHECK (((status)::text = ANY ((ARRAY['QUEUED'::character varying, 'RUNNING'::character varying, 'SUCCEEDED'::character varying, 'FAILED'::character varying, 'CANCELLED'::character varying])::text[])))
);


--
-- Name: placement_jobs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.placement_jobs ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.placement_jobs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: placement_plans; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.placement_plans (
    id bigint NOT NULL,
    voyage_stop_id bigint NOT NULL,
    previous_plan_id bigint,
    version integer DEFAULT 1 NOT NULL,
    plan_type character varying(20) DEFAULT 'AUTO'::character varying NOT NULL,
    algorithm_version character varying(50),
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    total_vehicle_count integer DEFAULT 0 NOT NULL,
    total_vehicle_weight_kg numeric(12,3) DEFAULT 0 NOT NULL,
    utilization_rate numeric(5,2),
    score numeric(10,4),
    input_snapshot jsonb NOT NULL,
    validation_result jsonb,
    created_by bigint,
    approved_by bigint,
    approved_at timestamp with time zone,
    change_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    voyage_id bigint NOT NULL,
    vessel_id bigint NOT NULL,
    job_id bigint,
    revision integer DEFAULT 1 NOT NULL,
    rejected_by bigint,
    rejected_at timestamp with time zone,
    rejection_reason text,
    execution_mode character varying(20) DEFAULT 'FINAL'::character varying NOT NULL,
    candidate_rank smallint,
    CONSTRAINT placement_plans_candidate_rank_check CHECK (((candidate_rank >= 1) AND (candidate_rank <= 3))),
    CONSTRAINT placement_plans_check CHECK (((previous_plan_id <> id) AND (version > 0) AND (revision > 0))),
    CONSTRAINT placement_plans_check1 CHECK ((((plan_type)::text = ANY ((ARRAY['AUTO'::character varying, 'MANUAL'::character varying])::text[])) AND ((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'APPROVED'::character varying, 'REJECTED'::character varying, 'SUPERSEDED'::character varying])::text[])))),
    CONSTRAINT placement_plans_check10 CHECK ((((execution_mode)::text <> 'VIRTUAL'::text) OR ((status)::text <> ALL ((ARRAY['APPROVED'::character varying, 'SUPERSEDED'::character varying])::text[])))),
    CONSTRAINT placement_plans_check2 CHECK (((total_vehicle_count >= 0) AND (total_vehicle_weight_kg >= (0)::numeric) AND ((utilization_rate >= (0)::numeric) AND (utilization_rate <= (100)::numeric)))),
    CONSTRAINT placement_plans_check3 CHECK (((jsonb_typeof(input_snapshot) = 'object'::text) AND (jsonb_typeof(validation_result) = 'object'::text))),
    CONSTRAINT placement_plans_check4 CHECK (((approved_at IS NULL) = (approved_by IS NULL))),
    CONSTRAINT placement_plans_check5 CHECK ((((status)::text = ANY ((ARRAY['APPROVED'::character varying, 'SUPERSEDED'::character varying])::text[])) = (approved_at IS NOT NULL))),
    CONSTRAINT placement_plans_check6 CHECK ((((status)::text = 'REJECTED'::text) = (rejected_at IS NOT NULL))),
    CONSTRAINT placement_plans_check7 CHECK ((((rejected_at IS NULL) AND (rejected_by IS NULL) AND (rejection_reason IS NULL)) OR ((rejected_at IS NOT NULL) AND (rejected_by IS NOT NULL) AND (rejection_reason IS NOT NULL) AND (btrim(rejection_reason) <> ''::text)))),
    CONSTRAINT placement_plans_check8 CHECK (((total_vehicle_weight_kg <> 'NaN'::numeric) AND (utilization_rate <> 'NaN'::numeric) AND (score <> 'NaN'::numeric))),
    CONSTRAINT placement_plans_check9 CHECK (((job_id IS NULL) OR (candidate_rank IS NOT NULL))),
    CONSTRAINT placement_plans_execution_mode_check CHECK (((execution_mode)::text = ANY ((ARRAY['VIRTUAL'::character varying, 'FINAL'::character varying, 'REARRANGEMENT'::character varying])::text[])))
);


--
-- Name: placement_plans_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.placement_plans ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.placement_plans_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: plate_logs; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.plate_logs (
    id bigint NOT NULL,
    reservation_vehicle_id bigint,
    port_id bigint NOT NULL,
    recognition_type character varying(20) NOT NULL,
    original_plate_number character varying(30),
    plate_number character varying(30),
    detection_confidence real,
    ocr_confidence real,
    quality_details jsonb,
    retry_count integer DEFAULT 0 NOT NULL,
    error_types jsonb,
    status character varying(30) NOT NULL,
    image_path text,
    corrected_plate_number character varying(30),
    recognized_at timestamp with time zone DEFAULT now() NOT NULL,
    corrected_by bigint,
    corrected_at timestamp with time zone,
    processing_time_ms integer,
    retry_details jsonb,
    recognition_session_id character varying(100) NOT NULL,
    voyage_stop_id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    matched_at timestamp with time zone,
    matched_by bigint,
    correction_history jsonb DEFAULT '[]'::jsonb NOT NULL,
    CONSTRAINT plate_logs_check CHECK ((((detection_confidence >= (0)::double precision) AND (detection_confidence <= (1)::double precision)) AND ((ocr_confidence >= (0)::double precision) AND (ocr_confidence <= (1)::double precision)))),
    CONSTRAINT plate_logs_check1 CHECK (((retry_count >= 0) AND (processing_time_ms >= 0))),
    CONSTRAINT plate_logs_check2 CHECK ((((corrected_by IS NULL) AND (corrected_at IS NULL) AND (corrected_plate_number IS NULL)) OR ((corrected_by IS NOT NULL) AND (corrected_at IS NOT NULL) AND (corrected_plate_number IS NOT NULL)))),
    CONSTRAINT plate_logs_check3 CHECK (((reservation_vehicle_id IS NULL) = (matched_at IS NULL))),
    CONSTRAINT plate_logs_check4 CHECK (((matched_by IS NULL) OR (matched_at IS NOT NULL))),
    CONSTRAINT plate_logs_correction_history_check CHECK ((jsonb_typeof(correction_history) = 'array'::text)),
    CONSTRAINT plate_logs_recognition_type_check CHECK (((recognition_type)::text = ANY ((ARRAY['ENTRY'::character varying, 'LOADING'::character varying, 'UNLOADING'::character varying, 'YARD_ENTRY'::character varying, 'YARD_EXIT'::character varying, 'REENTRY'::character varying])::text[]))),
    CONSTRAINT plate_logs_status_check CHECK (((status)::text = ANY ((ARRAY['SUCCESS'::character varying, 'NO_PLATE'::character varying, 'RECAPTURE_REQUIRED'::character varying, 'MANUAL_REVIEW'::character varying, 'ERROR'::character varying])::text[])))
);


--
-- Name: plate_logs_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.plate_logs ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.plate_logs_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: ports; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.ports (
    id bigint NOT NULL,
    port_code character varying(30) NOT NULL,
    name character varying(100) NOT NULL,
    address character varying(255),
    latitude numeric(9,6),
    longitude numeric(9,6),
    phone_number character varying(20),
    description text,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    equipment_config jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT ports_check CHECK (((btrim((port_code)::text) <> ''::text) AND (btrim((name)::text) <> ''::text))),
    CONSTRAINT ports_check1 CHECK ((((latitude >= ('-90'::integer)::numeric) AND (latitude <= (90)::numeric)) AND ((longitude >= ('-180'::integer)::numeric) AND (longitude <= (180)::numeric)))),
    CONSTRAINT ports_check2 CHECK (((latitude IS NULL) = (longitude IS NULL))),
    CONSTRAINT ports_check3 CHECK (((latitude <> 'NaN'::numeric) AND (longitude <> 'NaN'::numeric))),
    CONSTRAINT ports_equipment_config_check CHECK ((jsonb_typeof(equipment_config) = 'object'::text)),
    CONSTRAINT ports_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'INACTIVE'::character varying])::text[])))
);


--
-- Name: ports_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.ports ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.ports_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: refresh_sessions; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.refresh_sessions (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    token_hash character varying(255) NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    expires_at timestamp with time zone NOT NULL,
    revoked_at timestamp with time zone,
    CONSTRAINT refresh_sessions_check CHECK (((expires_at > created_at) AND ((revoked_at IS NULL) OR (revoked_at >= created_at))))
);


--
-- Name: refresh_sessions_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.refresh_sessions ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.refresh_sessions_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: refunds; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.refunds (
    id bigint NOT NULL,
    payment_id bigint NOT NULL,
    requested_by bigint,
    refund_key character varying(255),
    idempotency_key character varying(100) NOT NULL,
    cancellation_amount bigint NOT NULL,
    cancellation_fee bigint DEFAULT 0 NOT NULL,
    refund_amount bigint NOT NULL,
    refund_details jsonb NOT NULL,
    reason text,
    status character varying(20) DEFAULT 'REQUESTED'::character varying NOT NULL,
    requested_at timestamp with time zone DEFAULT now() NOT NULL,
    refunded_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    CONSTRAINT refunds_check CHECK (((cancellation_amount > 0) AND (cancellation_fee >= 0) AND (refund_amount >= 0) AND (cancellation_fee <= cancellation_amount) AND (refund_amount = (cancellation_amount - cancellation_fee)))),
    CONSTRAINT refunds_check1 CHECK ((((status)::text <> 'COMPLETED'::text) OR (refunded_at IS NOT NULL))),
    CONSTRAINT refunds_check2 CHECK ((refunded_at >= requested_at)),
    CONSTRAINT refunds_refund_details_check CHECK ((jsonb_typeof(refund_details) = 'object'::text)),
    CONSTRAINT refunds_status_check CHECK (((status)::text = ANY ((ARRAY['REQUESTED'::character varying, 'PROCESSING'::character varying, 'COMPLETED'::character varying, 'FAILED'::character varying, 'REJECTED'::character varying])::text[])))
);


--
-- Name: refunds_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.refunds ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.refunds_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: reservation_vehicles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reservation_vehicles (
    id bigint NOT NULL,
    reservation_id bigint NOT NULL,
    vehicle_id bigint,
    driver_passenger_id bigint NOT NULL,
    fare_id bigint NOT NULL,
    plate_number character varying(20) NOT NULL,
    vehicle_type character varying(30) NOT NULL,
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    height_mm integer NOT NULL,
    weight_kg numeric(12,3) NOT NULL,
    actual_weight_kg numeric(12,3),
    fare_amount bigint NOT NULL,
    status character varying(20) DEFAULT 'RESERVED'::character varying NOT NULL,
    spec_source character varying(20),
    checked_in_at timestamp with time zone,
    loaded_at timestamp with time zone,
    unloaded_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    voyage_id bigint NOT NULL,
    member_id bigint,
    booker_type character varying(10) DEFAULT 'MEMBER'::character varying NOT NULL,
    yard_state character varying(20),
    yard_space_code character varying(50),
    scale_code character varying(50),
    actual_position jsonb,
    allocated_space_pool character varying(20),
    whitelist_verified_at timestamp with time zone,
    whitelist_vehicle_id bigint,
    vehicle_model_id bigint,
    CONSTRAINT reservation_vehicles_actual_position_check CHECK ((jsonb_typeof(actual_position) = 'object'::text)),
    CONSTRAINT reservation_vehicles_allocated_space_pool_check CHECK (((allocated_space_pool)::text = ANY ((ARRAY['GENERAL'::character varying, 'WHITELIST'::character varying, 'ISLAND_RESIDENT'::character varying])::text[]))),
    CONSTRAINT reservation_vehicles_check CHECK (((((booker_type)::text = 'MEMBER'::text) AND (member_id IS NOT NULL)) OR (((booker_type)::text = 'GUEST'::text) AND (member_id IS NULL) AND (vehicle_id IS NULL)))),
    CONSTRAINT reservation_vehicles_check1 CHECK (((length_mm > 0) AND (width_mm > 0) AND (height_mm > 0) AND (weight_kg > (0)::numeric) AND (actual_weight_kg > (0)::numeric) AND (fare_amount >= 0))),
    CONSTRAINT reservation_vehicles_check2 CHECK ((((status)::text <> ALL ((ARRAY['CHECKED_IN'::character varying, 'LOADED'::character varying, 'UNLOADED'::character varying])::text[])) OR (checked_in_at IS NOT NULL))),
    CONSTRAINT reservation_vehicles_check3 CHECK ((((status)::text <> ALL ((ARRAY['LOADED'::character varying, 'UNLOADED'::character varying])::text[])) OR (loaded_at IS NOT NULL))),
    CONSTRAINT reservation_vehicles_check4 CHECK ((((status)::text <> 'UNLOADED'::text) OR (unloaded_at IS NOT NULL))),
    CONSTRAINT reservation_vehicles_check5 CHECK (((loaded_at IS NULL) OR ((checked_in_at IS NOT NULL) AND (actual_weight_kg IS NOT NULL) AND (loaded_at >= checked_in_at)))),
    CONSTRAINT reservation_vehicles_check6 CHECK (((unloaded_at IS NULL) OR ((loaded_at IS NOT NULL) AND (unloaded_at >= loaded_at)))),
    CONSTRAINT reservation_vehicles_check7 CHECK (((weight_kg <> 'NaN'::numeric) AND (actual_weight_kg <> 'NaN'::numeric))),
    CONSTRAINT reservation_vehicles_plate_number_check CHECK ((((plate_number)::text <> ''::text) AND ((plate_number)::text !~ '[[:space:]-]'::text))),
    CONSTRAINT reservation_vehicles_spec_source_ck CHECK (((spec_source)::text = ANY ((ARRAY['API'::character varying, 'MANUAL'::character varying, 'MOCK_API'::character varying])::text[]))),
    CONSTRAINT reservation_vehicles_status_check CHECK (((status)::text = ANY ((ARRAY['RESERVED'::character varying, 'CHECKED_IN'::character varying, 'LOADED'::character varying, 'UNLOADED'::character varying, 'CANCELLED'::character varying, 'NO_SHOW'::character varying])::text[]))),
    CONSTRAINT reservation_vehicles_vehicle_type_check CHECK (((vehicle_type)::text = ANY ((ARRAY['PASSENGER_CAR'::character varying, 'SUV'::character varying, 'VAN'::character varying, 'TRUCK'::character varying, 'BUS'::character varying, 'MOTORCYCLE'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT reservation_vehicles_whitelist_allocation_ck CHECK ((((allocated_space_pool)::text IS DISTINCT FROM 'WHITELIST'::text) OR (whitelist_verified_at IS NOT NULL))),
    CONSTRAINT reservation_vehicles_whitelist_reference_ck CHECK (((whitelist_vehicle_id IS NULL) OR (whitelist_verified_at IS NOT NULL))),
    CONSTRAINT reservation_vehicles_yard_state_check CHECK (((yard_state)::text = ANY ((ARRAY['WAITING'::character varying, 'TEMP_EXIT'::character varying, 'LEFT'::character varying])::text[])))
);


--
-- Name: reservation_vehicles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.reservation_vehicles ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.reservation_vehicles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: reservations; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.reservations (
    id bigint NOT NULL,
    reservation_number character varying(50) NOT NULL,
    member_id bigint,
    booker_type character varying(10) DEFAULT 'MEMBER'::character varying NOT NULL,
    voyage_id bigint NOT NULL,
    boarding_stop_id bigint NOT NULL,
    alighting_stop_id bigint NOT NULL,
    booker_name character varying(50) NOT NULL,
    booker_phone character varying(20) NOT NULL,
    booker_email character varying(255),
    total_amount bigint DEFAULT 0 NOT NULL,
    status character varying(30) DEFAULT 'PENDING'::character varying NOT NULL,
    expires_at timestamp with time zone,
    confirmed_at timestamp with time zone,
    cancelled_at timestamp with time zone,
    cancellation_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    boarding_stop_order integer NOT NULL,
    alighting_stop_order integer NOT NULL,
    booking_channel character varying(10) DEFAULT 'ONLINE'::character varying NOT NULL,
    created_by bigint,
    resident_verified_at timestamp with time zone,
    resident_verified_by bigint,
    round_trip_root_id bigint,
    change_details jsonb DEFAULT '{}'::jsonb NOT NULL,
    fare_snapshot jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT reservations_booking_channel_check CHECK (((booking_channel)::text = ANY ((ARRAY['ONLINE'::character varying, 'ONSITE'::character varying])::text[]))),
    CONSTRAINT reservations_change_details_check CHECK ((jsonb_typeof(change_details) = 'object'::text)),
    CONSTRAINT reservations_check CHECK (((boarding_stop_order < alighting_stop_order) AND (total_amount >= 0))),
    CONSTRAINT reservations_check1 CHECK (((((booker_type)::text = 'MEMBER'::text) AND (member_id IS NOT NULL)) OR (((booker_type)::text = 'GUEST'::text) AND (member_id IS NULL)))),
    CONSTRAINT reservations_check2 CHECK (((btrim((booker_name)::text) <> ''::text) AND (btrim((booker_phone)::text) <> ''::text))),
    CONSTRAINT reservations_check3 CHECK ((((booker_type)::text <> 'GUEST'::text) OR ((booker_email IS NOT NULL) AND (btrim((booker_email)::text) <> ''::text) AND ((booker_email)::text = lower(btrim((booker_email)::text)))))),
    CONSTRAINT reservations_check4 CHECK ((((status)::text <> 'PENDING'::text) OR (expires_at IS NOT NULL))),
    CONSTRAINT reservations_check5 CHECK ((((status)::text <> ALL ((ARRAY['CONFIRMED'::character varying, 'PARTIALLY_CANCELLED'::character varying, 'COMPLETED'::character varying])::text[])) OR (confirmed_at IS NOT NULL))),
    CONSTRAINT reservations_check6 CHECK ((((status)::text <> 'CANCELLED'::text) OR (cancelled_at IS NOT NULL))),
    CONSTRAINT reservations_check7 CHECK ((cancelled_at >= confirmed_at)),
    CONSTRAINT reservations_check8 CHECK (((round_trip_root_id IS NULL) OR (round_trip_root_id <> id))),
    CONSTRAINT reservations_fare_snapshot_check CHECK ((jsonb_typeof(fare_snapshot) = 'object'::text)),
    CONSTRAINT reservations_status_check CHECK (((status)::text = ANY ((ARRAY['PENDING'::character varying, 'CONFIRMED'::character varying, 'PARTIALLY_CANCELLED'::character varying, 'CANCELLED'::character varying, 'EXPIRED'::character varying, 'COMPLETED'::character varying])::text[])))
);


--
-- Name: reservations_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.reservations ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.reservations_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: resources; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.resources (
    id bigint NOT NULL,
    author_id bigint NOT NULL,
    category character varying(30) NOT NULL,
    title character varying(200) NOT NULL,
    content text NOT NULL,
    view_count integer DEFAULT 0 NOT NULL,
    download_count integer DEFAULT 0 NOT NULL,
    status character varying(20) DEFAULT 'DRAFT'::character varying NOT NULL,
    published_at timestamp with time zone,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deleted_at timestamp with time zone,
    CONSTRAINT resources_check CHECK ((((status)::text <> 'PUBLISHED'::text) OR (published_at IS NOT NULL))),
    CONSTRAINT resources_check1 CHECK (((view_count >= 0) AND (download_count >= 0))),
    CONSTRAINT resources_status_check CHECK (((status)::text = ANY ((ARRAY['DRAFT'::character varying, 'PUBLISHED'::character varying, 'HIDDEN'::character varying])::text[])))
);


--
-- Name: resources_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.resources ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.resources_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: stop_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.stop_assignments (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    voyage_stop_id bigint NOT NULL,
    assigned_by bigint NOT NULL,
    assigned_at timestamp with time zone DEFAULT now() NOT NULL,
    ended_at timestamp with time zone,
    active_role character varying(20) GENERATED ALWAYS AS (
CASE
    WHEN (ended_at IS NULL) THEN 'FIELD_MANAGER'::text
    ELSE NULL::text
END) STORED,
    CONSTRAINT stop_assignments_check CHECK ((ended_at >= assigned_at))
);


--
-- Name: stop_assignments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.stop_assignments ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.stop_assignments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: unplaced_vehicles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.unplaced_vehicles (
    placement_plan_id bigint NOT NULL,
    reservation_vehicle_id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    reason_code character varying(50) NOT NULL,
    details jsonb,
    CONSTRAINT unplaced_vehicles_details_check CHECK ((jsonb_typeof(details) = 'object'::text)),
    CONSTRAINT unplaced_vehicles_reason_code_check CHECK ((btrim((reason_code)::text) <> ''::text))
);


--
-- Name: vehicle_events; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicle_events (
    id bigint NOT NULL,
    reservation_vehicle_id bigint NOT NULL,
    voyage_stop_id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    actor_id bigint NOT NULL,
    event_type character varying(20) NOT NULL,
    plate_log_id bigint,
    placement_plan_id bigint,
    measured_weight_kg numeric(12,3),
    idempotency_key character varying(100) NOT NULL,
    occurred_at timestamp with time zone DEFAULT now() NOT NULL,
    details jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT vehicle_events_check CHECK ((((event_type)::text = 'WEIGH'::text) = (measured_weight_kg IS NOT NULL))),
    CONSTRAINT vehicle_events_check1 CHECK (((plate_log_id IS NULL) OR ((event_type)::text = ANY ((ARRAY['CHECK_IN'::character varying, 'LOAD'::character varying, 'UNLOAD'::character varying, 'YARD_ENTRY'::character varying, 'YARD_EXIT'::character varying, 'REENTRY'::character varying])::text[])))),
    CONSTRAINT vehicle_events_check2 CHECK ((((event_type)::text = 'LOAD'::text) = (placement_plan_id IS NOT NULL))),
    CONSTRAINT vehicle_events_details_check CHECK ((jsonb_typeof(details) = 'object'::text)),
    CONSTRAINT vehicle_events_event_type_check CHECK (((event_type)::text = ANY ((ARRAY['CHECK_IN'::character varying, 'WEIGH'::character varying, 'LOAD'::character varying, 'UNLOAD'::character varying, 'SCALE_ASSIGN'::character varying, 'SCALE_RELEASE'::character varying, 'YARD_ENTRY'::character varying, 'YARD_EXIT'::character varying, 'REENTRY'::character varying, 'POSITION'::character varying, 'BARRIER'::character varying])::text[]))),
    CONSTRAINT vehicle_events_measured_weight_kg_check CHECK (((measured_weight_kg > (0)::numeric) AND (measured_weight_kg <> 'NaN'::numeric)))
);


--
-- Name: vehicle_events_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vehicle_events ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vehicle_events_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vehicle_models; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicle_models (
    id bigint NOT NULL,
    manufacturer character varying(50) NOT NULL,
    model_name character varying(100) NOT NULL,
    model_year integer,
    trim_name character varying(100),
    vehicle_type character varying(30) NOT NULL,
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    height_mm integer NOT NULL,
    curb_weight_kg numeric(12,3) NOT NULL,
    max_weight_kg numeric(12,3),
    seat_count integer,
    source character varying(255),
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    fare_class_code character varying(30),
    default_weight_kg numeric(10,2),
    CONSTRAINT vehicle_models_check CHECK (((length_mm > 0) AND (width_mm > 0) AND (height_mm > 0) AND (curb_weight_kg > (0)::numeric))),
    CONSTRAINT vehicle_models_check1 CHECK (((seat_count > 0) AND (model_year >= 1886) AND (max_weight_kg >= curb_weight_kg))),
    CONSTRAINT vehicle_models_check2 CHECK (((curb_weight_kg <> 'NaN'::numeric) AND (max_weight_kg <> 'NaN'::numeric))),
    CONSTRAINT vehicle_models_vehicle_type_check CHECK (((vehicle_type)::text = ANY ((ARRAY['PASSENGER_CAR'::character varying, 'SUV'::character varying, 'VAN'::character varying, 'TRUCK'::character varying, 'BUS'::character varying, 'MOTORCYCLE'::character varying, 'OTHER'::character varying])::text[])))
);


--
-- Name: vehicle_models_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vehicle_models ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vehicle_models_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vehicle_placements; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicle_placements (
    id bigint NOT NULL,
    placement_plan_id bigint NOT NULL,
    reservation_vehicle_id bigint NOT NULL,
    vessel_deck_id bigint NOT NULL,
    x_mm integer NOT NULL,
    y_mm integer NOT NULL,
    rotation_deg integer DEFAULT 0 NOT NULL,
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    height_mm integer NOT NULL,
    weight_kg numeric(12,3) NOT NULL,
    loading_order integer,
    unloading_order integer,
    is_fixed boolean DEFAULT false NOT NULL,
    is_manually_modified boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    voyage_id bigint NOT NULL,
    vessel_id bigint NOT NULL,
    CONSTRAINT vehicle_placements_check CHECK (((x_mm >= 0) AND (y_mm >= 0) AND ((rotation_deg >= 0) AND (rotation_deg <= 359)))),
    CONSTRAINT vehicle_placements_check1 CHECK (((length_mm > 0) AND (width_mm > 0) AND (height_mm > 0) AND (weight_kg > (0)::numeric))),
    CONSTRAINT vehicle_placements_check2 CHECK (((loading_order > 0) AND (unloading_order > 0))),
    CONSTRAINT vehicle_placements_weight_kg_check CHECK ((weight_kg <> 'NaN'::numeric))
);


--
-- Name: vehicle_placements_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vehicle_placements ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vehicle_placements_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vehicles; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vehicles (
    id bigint NOT NULL,
    member_id bigint,
    vehicle_model_id bigint,
    plate_number character varying(20) NOT NULL,
    vehicle_type character varying(30) NOT NULL,
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    height_mm integer NOT NULL,
    curb_weight_kg numeric(12,3) NOT NULL,
    is_primary boolean DEFAULT false NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deleted_at timestamp with time zone,
    whitelist_enabled boolean DEFAULT false NOT NULL,
    whitelist_type character varying(30),
    whitelist_organization character varying(100),
    whitelist_valid_until date,
    expected_loaded_weight_kg numeric(12,3),
    registration_source character varying(20) DEFAULT 'MANUAL'::character varying NOT NULL,
    CONSTRAINT vehicles_check CHECK (((length_mm > 0) AND (width_mm > 0) AND (height_mm > 0) AND (curb_weight_kg > (0)::numeric))),
    CONSTRAINT vehicles_curb_weight_kg_check CHECK ((curb_weight_kg <> 'NaN'::numeric)),
    CONSTRAINT vehicles_expected_loaded_weight_ck CHECK (((expected_loaded_weight_kg > (0)::numeric) AND (expected_loaded_weight_kg <> 'NaN'::numeric))),
    CONSTRAINT vehicles_institution_ck CHECK (((member_id IS NOT NULL) OR ((NOT is_primary) AND (whitelist_enabled OR (whitelist_type IS NOT NULL) OR ((registration_source)::text = ANY ((ARRAY['API'::character varying, 'MOCK_API'::character varying])::text[])))))),
    CONSTRAINT vehicles_lookup_model_ck CHECK ((((registration_source)::text <> ALL ((ARRAY['API'::character varying, 'MOCK_API'::character varying])::text[])) OR (vehicle_model_id IS NOT NULL))),
    CONSTRAINT vehicles_mock_owner_ck CHECK ((((registration_source)::text <> 'MOCK_API'::text) OR ((member_id IS NULL) AND (NOT is_primary) AND (NOT whitelist_enabled) AND (whitelist_type IS NULL)))),
    CONSTRAINT vehicles_plate_number_check CHECK ((((plate_number)::text <> ''::text) AND ((plate_number)::text !~ '[[:space:]-]'::text))),
    CONSTRAINT vehicles_registration_source_ck CHECK (((registration_source)::text = ANY ((ARRAY['MANUAL'::character varying, 'API'::character varying, 'MOCK_API'::character varying])::text[]))),
    CONSTRAINT vehicles_vehicle_type_check CHECK (((vehicle_type)::text = ANY ((ARRAY['PASSENGER_CAR'::character varying, 'SUV'::character varying, 'VAN'::character varying, 'TRUCK'::character varying, 'BUS'::character varying, 'MOTORCYCLE'::character varying, 'OTHER'::character varying])::text[]))),
    CONSTRAINT vehicles_whitelist_metadata_ck CHECK (((NOT whitelist_enabled) OR ((whitelist_type IS NOT NULL) AND (whitelist_organization IS NOT NULL) AND (btrim((whitelist_organization)::text) <> ''::text) AND (whitelist_valid_until IS NOT NULL) AND (expected_loaded_weight_kg IS NOT NULL)))),
    CONSTRAINT vehicles_whitelist_type_ck CHECK (((whitelist_type)::text = ANY ((ARRAY['ESSENTIAL_CARGO'::character varying, 'POSTAL'::character varying, 'CONTRACT'::character varying])::text[])))
);


--
-- Name: vehicles_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vehicles ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vehicles_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vessel_assignments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vessel_assignments (
    id bigint NOT NULL,
    member_id bigint NOT NULL,
    vessel_id bigint NOT NULL,
    assigned_by bigint NOT NULL,
    assigned_at timestamp with time zone DEFAULT now() NOT NULL,
    ended_at timestamp with time zone,
    active_role character varying(20) GENERATED ALWAYS AS (
CASE
    WHEN (ended_at IS NULL) THEN 'VESSEL_MANAGER'::text
    ELSE NULL::text
END) STORED,
    CONSTRAINT vessel_assignments_check CHECK ((ended_at >= assigned_at))
);


--
-- Name: vessel_assignments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vessel_assignments ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vessel_assignments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vessel_decks; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vessel_decks (
    id bigint NOT NULL,
    vessel_id bigint NOT NULL,
    deck_name character varying(50) NOT NULL,
    deck_level integer DEFAULT 1 NOT NULL,
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    height_mm integer NOT NULL,
    max_weight_kg numeric(12,3) NOT NULL,
    layout_data jsonb NOT NULL,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    usable_vehicle_area_mm2 bigint,
    protected_vehicle_zones jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT deck_layout_shape_ck CHECK (((jsonb_typeof(layout_data) = 'object'::text) AND (layout_data ?& ARRAY['boundary'::text, 'obstacles'::text, 'lanes'::text, 'ramps'::text]) AND (jsonb_typeof((layout_data -> 'boundary'::text)) = 'array'::text) AND (jsonb_typeof((layout_data -> 'obstacles'::text)) = 'array'::text) AND (jsonb_typeof((layout_data -> 'lanes'::text)) = 'array'::text) AND (jsonb_typeof((layout_data -> 'ramps'::text)) = 'array'::text))),
    CONSTRAINT vessel_decks_check CHECK (((length_mm > 0) AND (width_mm > 0) AND (height_mm > 0) AND (max_weight_kg > (0)::numeric))),
    CONSTRAINT vessel_decks_deck_name_check CHECK ((btrim((deck_name)::text) <> ''::text)),
    CONSTRAINT vessel_decks_max_weight_kg_check CHECK ((max_weight_kg <> 'NaN'::numeric)),
    CONSTRAINT vessel_decks_protected_zones_ck CHECK (((jsonb_typeof(protected_vehicle_zones) = 'object'::text) AND ((NOT (protected_vehicle_zones ? 'WHITELIST'::text)) OR (jsonb_typeof((protected_vehicle_zones -> 'WHITELIST'::text)) = 'array'::text)) AND ((NOT (protected_vehicle_zones ? 'ISLAND_RESIDENT'::text)) OR (jsonb_typeof((protected_vehicle_zones -> 'ISLAND_RESIDENT'::text)) = 'array'::text)) AND ((protected_vehicle_zones = '{}'::jsonb) OR (usable_vehicle_area_mm2 IS NOT NULL)))),
    CONSTRAINT vessel_decks_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'INACTIVE'::character varying])::text[]))),
    CONSTRAINT vessel_decks_usable_vehicle_area_mm2_check CHECK ((usable_vehicle_area_mm2 > 0))
);


--
-- Name: vessel_decks_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vessel_decks ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vessel_decks_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: vessels; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.vessels (
    id bigint NOT NULL,
    vessel_code character varying(30) NOT NULL,
    name character varying(100) NOT NULL,
    registration_number character varying(50),
    vessel_type character varying(30) NOT NULL,
    operator_name character varying(100),
    length_mm integer NOT NULL,
    width_mm integer NOT NULL,
    gross_tonnage numeric(12,3),
    max_passengers integer NOT NULL,
    max_vehicles integer NOT NULL,
    max_vehicle_weight_kg numeric(12,3) NOT NULL,
    max_total_load_kg numeric(12,3) NOT NULL,
    description text,
    image_url text,
    status character varying(20) DEFAULT 'ACTIVE'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    online_weight_ratio numeric(5,4) DEFAULT 0.8 NOT NULL,
    CONSTRAINT vessels_check CHECK (((btrim((vessel_code)::text) <> ''::text) AND (btrim((name)::text) <> ''::text) AND (btrim((vessel_type)::text) <> ''::text))),
    CONSTRAINT vessels_check1 CHECK (((length_mm > 0) AND (width_mm > 0) AND (gross_tonnage > (0)::numeric))),
    CONSTRAINT vessels_check2 CHECK (((max_passengers > 0) AND (max_vehicles > 0) AND (max_vehicle_weight_kg > (0)::numeric) AND (max_total_load_kg >= max_vehicle_weight_kg))),
    CONSTRAINT vessels_check3 CHECK (((gross_tonnage <> 'NaN'::numeric) AND (max_vehicle_weight_kg <> 'NaN'::numeric) AND (max_total_load_kg <> 'NaN'::numeric))),
    CONSTRAINT vessels_online_weight_ratio_check CHECK (((online_weight_ratio >= (0)::numeric) AND (online_weight_ratio <= (1)::numeric))),
    CONSTRAINT vessels_status_check CHECK (((status)::text = ANY ((ARRAY['ACTIVE'::character varying, 'MAINTENANCE'::character varying, 'INACTIVE'::character varying])::text[])))
);


--
-- Name: vessels_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.vessels ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.vessels_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: voyage_segments; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.voyage_segments (
    id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    departure_stop_id bigint NOT NULL,
    arrival_stop_id bigint NOT NULL,
    segment_order integer NOT NULL,
    status character varying(20) DEFAULT 'OPEN'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    arrival_order integer GENERATED ALWAYS AS ((segment_order + 1)) STORED,
    placement_input_revision bigint DEFAULT 0 NOT NULL,
    whitelist_released_at timestamp with time zone,
    island_resident_released_at timestamp with time zone,
    protection_release_details jsonb DEFAULT '[]'::jsonb NOT NULL,
    CONSTRAINT voyage_segments_check CHECK (((segment_order > 0) AND (departure_stop_id <> arrival_stop_id))),
    CONSTRAINT voyage_segments_placement_input_revision_check CHECK ((placement_input_revision >= 0)),
    CONSTRAINT voyage_segments_protection_release_details_check CHECK ((jsonb_typeof(protection_release_details) = 'array'::text)),
    CONSTRAINT voyage_segments_status_check CHECK (((status)::text = ANY ((ARRAY['OPEN'::character varying, 'CLOSED'::character varying, 'CANCELLED'::character varying])::text[])))
);


--
-- Name: voyage_segments_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.voyage_segments ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.voyage_segments_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: voyage_stops; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.voyage_stops (
    id bigint NOT NULL,
    voyage_id bigint NOT NULL,
    port_id bigint NOT NULL,
    stop_order integer NOT NULL,
    scheduled_arrival_at timestamp with time zone,
    scheduled_departure_at timestamp with time zone,
    actual_arrival_at timestamp with time zone,
    actual_departure_at timestamp with time zone,
    boarding_allowed boolean DEFAULT true NOT NULL,
    alighting_allowed boolean DEFAULT true NOT NULL,
    reservation_deadline_at timestamp with time zone,
    boarding_deadline_at timestamp with time zone,
    status character varying(20) DEFAULT 'SCHEDULED'::character varying NOT NULL,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    deadline_overrides jsonb DEFAULT '{}'::jsonb NOT NULL,
    CONSTRAINT voyage_stops_check CHECK (((scheduled_departure_at >= scheduled_arrival_at) AND (actual_departure_at >= actual_arrival_at))),
    CONSTRAINT voyage_stops_check1 CHECK (((reservation_deadline_at <= boarding_deadline_at) AND (reservation_deadline_at <= scheduled_departure_at) AND (boarding_deadline_at <= scheduled_departure_at))),
    CONSTRAINT voyage_stops_check2 CHECK ((((NOT boarding_allowed) OR (scheduled_departure_at IS NOT NULL)) AND ((NOT alighting_allowed) OR (scheduled_arrival_at IS NOT NULL)))),
    CONSTRAINT voyage_stops_status_check CHECK (((status)::text = ANY ((ARRAY['SCHEDULED'::character varying, 'BOARDING'::character varying, 'DEPARTED'::character varying, 'ARRIVED'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT voyage_stops_stop_order_check CHECK ((stop_order > 0))
);


--
-- Name: voyage_stops_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.voyage_stops ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.voyage_stops_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Name: voyages; Type: TABLE; Schema: public; Owner: -
--

CREATE TABLE public.voyages (
    id bigint NOT NULL,
    vessel_id bigint NOT NULL,
    voyage_number character varying(50) NOT NULL,
    operation_date date NOT NULL,
    scheduled_departure_at timestamp with time zone NOT NULL,
    scheduled_arrival_at timestamp with time zone NOT NULL,
    actual_departure_at timestamp with time zone,
    actual_arrival_at timestamp with time zone,
    status character varying(30) DEFAULT 'SCHEDULED'::character varying NOT NULL,
    status_reason text,
    created_at timestamp with time zone DEFAULT now() NOT NULL,
    updated_at timestamp with time zone,
    online_booking_closes_at timestamp with time zone,
    vehicle_space_policy_snapshot jsonb,
    CONSTRAINT voyages_check CHECK ((scheduled_arrival_at > scheduled_departure_at)),
    CONSTRAINT voyages_check1 CHECK (((actual_arrival_at IS NULL) OR ((actual_departure_at IS NOT NULL) AND (actual_arrival_at >= actual_departure_at)))),
    CONSTRAINT voyages_protection_weight_shape_ck CHECK (((vehicle_space_policy_snapshot IS NULL) OR (((NOT (vehicle_space_policy_snapshot ? 'whitelistReservedWeightKg'::text)) OR
CASE
    WHEN (jsonb_typeof((vehicle_space_policy_snapshot -> 'whitelistReservedWeightKg'::text)) = 'number'::text) THEN (((vehicle_space_policy_snapshot ->> 'whitelistReservedWeightKg'::text))::numeric >= (0)::numeric)
    ELSE false
END) AND ((NOT (vehicle_space_policy_snapshot ? 'islandResidentReservedWeightKg'::text)) OR
CASE
    WHEN (jsonb_typeof((vehicle_space_policy_snapshot -> 'islandResidentReservedWeightKg'::text)) = 'number'::text) THEN (((vehicle_space_policy_snapshot ->> 'islandResidentReservedWeightKg'::text))::numeric >= (0)::numeric)
    ELSE false
END)))),
    CONSTRAINT voyages_status_check CHECK (((status)::text = ANY ((ARRAY['SCHEDULED'::character varying, 'BOARDING'::character varying, 'SAILING'::character varying, 'DELAYED'::character varying, 'COMPLETED'::character varying, 'CANCELLED'::character varying])::text[]))),
    CONSTRAINT voyages_vehicle_space_policy_ck CHECK (((vehicle_space_policy_snapshot IS NULL) OR ((jsonb_typeof(vehicle_space_policy_snapshot) = 'object'::text) AND ((vehicle_space_policy_snapshot @> '{"whitelistPercent": 10, "islandResidentPercent": 20}'::jsonb) IS TRUE) AND (NOT (jsonb_typeof((vehicle_space_policy_snapshot -> 'decks'::text)) IS DISTINCT FROM 'array'::text)) AND (online_booking_closes_at IS NOT NULL))))
);


--
-- Name: voyages_id_seq; Type: SEQUENCE; Schema: public; Owner: -
--

ALTER TABLE public.voyages ALTER COLUMN id ADD GENERATED BY DEFAULT AS IDENTITY (
    SEQUENCE NAME public.voyages_id_seq
    START WITH 1
    INCREMENT BY 1
    NO MINVALUE
    NO MAXVALUE
    CACHE 1
);


--
-- Data for Name: guest_email_challenges; Type: TABLE DATA; Schema: backup_20261217; Owner: -
--




--
-- Data for Name: reservation_vehicles; Type: TABLE DATA; Schema: backup_20261217; Owner: -
--




--
-- Data for Name: reservations; Type: TABLE DATA; Schema: backup_20261217; Owner: -
--




--
-- Data for Name: voyage_segments; Type: TABLE DATA; Schema: backup_20261217; Owner: -
--




--
-- Data for Name: voyages; Type: TABLE DATA; Schema: backup_20261217; Owner: -
--




--
-- Data for Name: access_audits; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: attachments; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: faqs; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: fares; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.fares (id, departure_port_id, arrival_port_id, fare_type, category, amount, status, created_at, updated_at) FROM stdin;
1	1	2	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
2	1	2	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
3	1	2	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
4	1	2	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
5	1	2	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
6	1	3	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
7	1	3	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
8	1	3	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
9	1	3	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
10	1	3	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
11	1	4	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
12	1	4	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
13	1	4	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
14	1	4	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
15	1	4	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
16	1	5	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
17	1	5	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
18	1	5	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
19	1	5	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
20	1	5	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
21	2	1	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
22	2	1	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
23	2	1	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
24	2	1	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
25	2	1	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
26	2	3	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
27	2	3	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
28	2	3	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
29	2	3	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
30	2	3	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
31	2	4	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
32	2	4	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
33	2	4	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
34	2	4	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
35	2	4	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
36	2	5	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
37	2	5	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
38	2	5	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
39	2	5	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
40	2	5	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
41	3	1	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
42	3	1	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
43	3	1	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
44	3	1	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
45	3	1	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
46	3	2	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
47	3	2	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
48	3	2	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
49	3	2	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
50	3	2	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
51	3	4	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
52	3	4	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
53	3	4	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
54	3	4	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
55	3	4	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
56	3	5	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
57	3	5	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
58	3	5	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
59	3	5	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
60	3	5	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
61	4	1	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
62	4	1	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
63	4	1	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
64	4	1	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
65	4	1	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
66	4	2	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
67	4	2	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
68	4	2	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
69	4	2	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
70	4	2	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
71	4	3	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
72	4	3	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
73	4	3	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
74	4	3	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
75	4	3	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
76	4	5	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
77	4	5	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
78	4	5	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
79	4	5	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
80	4	5	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
81	5	1	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
82	5	1	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
83	5	1	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
84	5	1	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
85	5	1	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
86	5	2	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
87	5	2	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
88	5	2	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
89	5	2	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
90	5	2	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
91	5	3	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
92	5	3	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
93	5	3	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
94	5	3	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
95	5	3	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
96	5	4	PASSENGER	ADULT	10000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
97	5	4	VEHICLE	PASSENGER_CAR	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
98	5	4	VEHICLE	TRUCK	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
99	5	4	VEHICLE	OTHER	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
100	5	4	VEHICLE	BUS	30000	ACTIVE	2026-12-15 14:49:16.073738+09	\N
\.


--
-- Data for Name: guest_booking_sessions; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: guest_email_challenges; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: member_consents; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: members; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.members (id, login_id, password_hash, name, birth_date, gender, email, phone_number, role, status, last_login_at, created_at, updated_at, deleted_at, email_verified_at, personal_data_purged_at, login_id_mail_requested_at, password_reset_requested_at, password_reset_token_hash, google_subject, inquiries, notifications, naver_subject, kakao_subject, island_resident_verification, island_resident_application, island_resident_evidence) FROM stdin;
4021	admin	$2a$10$enGwXn6J6FevmXf6yuPUaO/T3YbNmANQsWqLaVcEh6ZaHPOASWc4u	테스트 일반 관리자	\N	\N	admin@example.invalid	01000000004	ADMIN	ACTIVE	2026-12-17 11:36:36.575918+09	2026-12-15 18:41:11.176275+09	2026-12-17 11:36:36.713161+09	\N	2026-12-15 18:41:11.176275+09	\N	\N	\N	\N	\N	[]	[]	\N	\N	\N	\N	\N
3	vesselmanager	$2a$10$QnkXB/fz4B3yevUT31MQieAE51rX3JQa3OJwbv5keRFehuSN14uBm	선박 관리자	\N	\N	seedc5e2914dd3ship@example.invalid	01000000003	VESSEL_MANAGER	ACTIVE	2026-12-17 12:31:50.204535+09	2026-12-15 14:49:16.073738+09	2026-12-17 12:31:50.217658+09	\N	2026-12-15 18:40:47.242949+09	\N	\N	\N	\N	\N	[]	[]	\N	\N	\N	\N	\N
2	fieldmanager	$2a$10$odHxNc1KeWRQTfVO3OMeNu.Xd5r/qs9n1RBx1CDmPtBshY.DK2A8m	현장 관리자	\N	\N	seedc5e2914dd3field@example.invalid	01000000002	FIELD_MANAGER	ACTIVE	2026-12-17 12:32:16.68134+09	2026-12-15 14:49:16.073738+09	2026-12-17 12:32:16.697203+09	\N	2026-12-15 18:40:47.242949+09	\N	\N	\N	\N	\N	[]	[]	\N	\N	\N	\N	\N
1	superadmin	$2a$10$0BI4QG4PvaBT2XTJqoasdu4AHSS4sKd/c/rNGx2YcmXZas/R2HuTW	테스트 관리자	\N	\N	seedc5e2914dd3admin@example.invalid	01000000001	SUPER_ADMIN	ACTIVE	2026-12-17 12:32:38.434031+09	2026-12-15 14:49:16.073738+09	2026-12-17 12:32:38.437739+09	\N	2026-12-15 18:40:47.242949+09	\N	\N	\N	\N	\N	[]	[]	\N	\N	\N	\N	\N
\.


--
-- Data for Name: notices; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: passenger_events; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: passengers; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: payments; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: placement_jobs; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: placement_plans; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: plate_logs; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: ports; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.ports (id, port_code, name, address, latitude, longitude, phone_number, description, status, created_at, updated_at, equipment_config) FROM stdin;
1	seedc5e2914dd31	인천	\N	\N	\N	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	{}
2	seedc5e2914dd32	자월	\N	\N	\N	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	{}
3	seedc5e2914dd33	승봉	\N	\N	\N	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	{}
4	seedc5e2914dd34	대이작	\N	\N	\N	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	{}
5	seedc5e2914dd35	소이작	\N	\N	\N	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	{}
\.


--
-- Data for Name: refresh_sessions; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: refunds; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: reservation_vehicles; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: reservations; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: resources; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: stop_assignments; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: unplaced_vehicles; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: vehicle_events; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: vehicle_models; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.vehicle_models (id, manufacturer, model_name, model_year, trim_name, vehicle_type, length_mm, width_mm, height_mm, curb_weight_kg, max_weight_kg, seat_count, source, created_at, updated_at, fare_class_code, default_weight_kg) FROM stdin;
1	현대	에쿠스 리무진 (VI)	\N	대형승용차	PASSENGER_CAR	5460	1900	1495	1900.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 2030~2140 kg; 평균 근사치	2026-12-15 14:49:16.073738+09	\N	\N	2200.00
2	현대	메가트럭 5톤 초장축 카고	\N	5톤 트럭	TRUCK	8660	2420	2660	5430.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 5430 kg; 카탈로그 기준	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	10580.00
3	현대	포터2 초장축	\N	1톤 트럭	TRUCK	5135	1740	1970	1705.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 1705 kg; 카탈로그 기준	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	3015.00
4	John Deere	6140R/6150R	\N	트랙(트랙터)	OTHER	4855	2310	2915	5000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 6520 kg; 표준 근사치	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	6520.00
5	현대	유니버스 11.4m급	\N	버스	BUS	11395	2500	3780	11000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 11200~12500 kg; 근사치	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	16748.00
6	타타대우	뉴 프리마 18톤 장축 카고	\N	18톤 트럭	TRUCK	12610	2490	2870	13070.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 13070 kg; 카탈로그 기준	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	30735.00
7	현대	엑시언트 25톤 카고	\N	25톤 트럭	TRUCK	12630	2495	2980	15000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 14500~15500 kg; 표준값	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	38990.00
8	타타대우	프리마 6㎥ 콘크리트 믹서트럭	\N	믹서트럭	TRUCK	8315	2490	3835	12000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 11800~12300 kg; 미적재 근사치	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	26050.00
9	미지정	대형 콘크리트 펌프카 13.8m급	\N	펌프(펌프카)	TRUCK	13815	2495	3950	18000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 28000~39410 kg; 표준값 과소 산정 주의	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	39410.00
10	미지정	15톤급 덤프트럭	\N	덤프트럭	TRUCK	8990	2490	3200	12000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 11500~12800 kg; 미적재 근사치	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	37800.00
11	HD현대/두산	08W~10LC급 굴착기	\N	포크레인(굴착기)	OTHER	11110	3340	4300	22000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 22000~30000 kg; 자체 중량 기준	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	38400.00
12	미지정	40ft 트랙터+샤시 결합체	\N	트레일러	TRUCK	16700	2490	3455	15000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 14000~16000 kg; 결합체 합산	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	38860.00
13	미지정	20kl 대형 탱크로리	\N	20kl 탱크로리	TRUCK	9835	2490	3195	11000.000	\N	\N	사용자 제공 표준 제원 (독립 검증 없음); 대표 모델 공차중량: 10500~11500 kg; 빈 탱크 근사치	2026-12-15 14:49:16.073738+09	2026-12-15 18:06:52.359877+09	\N	25865.00
\.


--
-- Data for Name: vehicle_placements; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: vehicles; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.vehicles (id, member_id, vehicle_model_id, plate_number, vehicle_type, length_mm, width_mm, height_mm, curb_weight_kg, is_primary, created_at, updated_at, deleted_at, whitelist_enabled, whitelist_type, whitelist_organization, whitelist_valid_until, expected_loaded_weight_kg, registration_source) FROM stdin;
1	\N	3	99테c5e2	TRUCK	5135	1740	1970	1705.000	f	2026-12-15 14:49:16.073738+09	\N	\N	t	POSTAL	테스트 우편기관	2027-12-15	2200.000	MANUAL
1290	\N	2	85가9001	TRUCK	8660	2420	2660	5430.000	f	2026-12-15 16:53:16.902239+09	\N	\N	t	ESSENTIAL_CARGO	테스트 생필품 물류센터	2027-12-15	8500.000	MANUAL
1291	\N	3	85가9002	TRUCK	5135	1740	1970	1705.000	f	2026-12-15 16:53:16.902239+09	\N	\N	t	CONTRACT	테스트 계약 거래처	2027-12-15	2400.000	MANUAL
\.


--
-- Data for Name: vessel_assignments; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.vessel_assignments (id, member_id, vessel_id, assigned_by, assigned_at, ended_at) FROM stdin;
1	3	1	1	2026-12-15 14:49:16.073738+09	\N
\.


--
-- Data for Name: vessel_decks; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.vessel_decks (id, vessel_id, deck_name, deck_level, length_mm, width_mm, height_mm, max_weight_kg, layout_data, status, created_at, updated_at, usable_vehicle_area_mm2, protected_vehicle_zones) FROM stdin;
1	1	TEST MAIN	1	55000	12000	4500	140000.000	{"lanes": [], "ramps": [], "boundary": [[0, 0], [55000, 0], [55000, 12000], [0, 12000]], "obstacles": []}	ACTIVE	2026-12-15 14:49:16.073738+09	\N	660000000	{"WHITELIST": [], "ISLAND_RESIDENT": []}
\.


--
-- Data for Name: vessels; Type: TABLE DATA; Schema: public; Owner: -
--

COPY public.vessels (id, vessel_code, name, registration_number, vessel_type, operator_name, length_mm, width_mm, gross_tonnage, max_passengers, max_vehicles, max_vehicle_weight_kg, max_total_load_kg, description, image_url, status, created_at, updated_at, online_weight_ratio) FROM stdin;
1	seedc5e2914dd3	테스트 카페리	\N	CAR_FERRY	\N	65000	14000	592.000	600	50	140000.000	177277.000	\N	\N	ACTIVE	2026-12-15 14:49:16.073738+09	\N	0.8000
\.


--
-- Data for Name: voyage_segments; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: voyage_stops; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Data for Name: voyages; Type: TABLE DATA; Schema: public; Owner: -
--




--
-- Name: access_audits_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.access_audits_id_seq', 1, false);


--
-- Name: attachments_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.attachments_id_seq', 1, false);


--
-- Name: faqs_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.faqs_id_seq', 8, true);


--
-- Name: fares_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.fares_id_seq', 100, true);


--
-- Name: guest_booking_sessions_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.guest_booking_sessions_id_seq', 1, false);


--
-- Name: members_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.members_id_seq', 4021, true);


--
-- Name: notices_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.notices_id_seq', 8, true);


--
-- Name: passenger_events_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.passenger_events_id_seq', 1, false);


--
-- Name: passengers_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.passengers_id_seq', 480, true);


--
-- Name: payments_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.payments_id_seq', 480, true);


--
-- Name: placement_jobs_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.placement_jobs_id_seq', 96, true);


--
-- Name: placement_plans_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.placement_plans_id_seq', 96, true);


--
-- Name: plate_logs_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.plate_logs_id_seq', 384, true);


--
-- Name: ports_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.ports_id_seq', 5, true);


--
-- Name: refresh_sessions_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.refresh_sessions_id_seq', 40, true);


--
-- Name: refunds_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.refunds_id_seq', 96, true);


--
-- Name: reservation_vehicles_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.reservation_vehicles_id_seq', 480, true);


--
-- Name: reservations_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.reservations_id_seq', 480, true);


--
-- Name: resources_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.resources_id_seq', 1, false);


--
-- Name: stop_assignments_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.stop_assignments_id_seq', 96, true);


--
-- Name: vehicle_events_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vehicle_events_id_seq', 768, true);


--
-- Name: vehicle_models_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vehicle_models_id_seq', 13, true);


--
-- Name: vehicle_placements_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vehicle_placements_id_seq', 384, true);


--
-- Name: vehicles_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vehicles_id_seq', 1291, true);


--
-- Name: vessel_assignments_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vessel_assignments_id_seq', 1, true);


--
-- Name: vessel_decks_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vessel_decks_id_seq', 1, true);


--
-- Name: vessels_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.vessels_id_seq', 1, true);


--
-- Name: voyage_segments_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.voyage_segments_id_seq', 384, true);


--
-- Name: voyage_stops_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.voyage_stops_id_seq', 480, true);


--
-- Name: voyages_id_seq; Type: SEQUENCE SET; Schema: public; Owner: -
--

SELECT pg_catalog.setval('public.voyages_id_seq', 577, true);


--
-- Name: access_audits access_audits_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.access_audits
    ADD CONSTRAINT access_audits_pkey PRIMARY KEY (id);


--
-- Name: attachments attachments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attachments
    ADD CONSTRAINT attachments_pkey PRIMARY KEY (id);


--
-- Name: attachments attachments_storage_path_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attachments
    ADD CONSTRAINT attachments_storage_path_key UNIQUE (storage_path);


--
-- Name: faqs faqs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.faqs
    ADD CONSTRAINT faqs_pkey PRIMARY KEY (id);


--
-- Name: fares fares_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.fares
    ADD CONSTRAINT fares_pkey PRIMARY KEY (id);


--
-- Name: guest_booking_sessions guest_booking_sessions_email_challenge_id_purpose_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_booking_sessions
    ADD CONSTRAINT guest_booking_sessions_email_challenge_id_purpose_key UNIQUE (email_challenge_id, purpose);


--
-- Name: guest_booking_sessions guest_booking_sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_booking_sessions
    ADD CONSTRAINT guest_booking_sessions_pkey PRIMARY KEY (id);


--
-- Name: guest_booking_sessions guest_booking_sessions_token_hash_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_booking_sessions
    ADD CONSTRAINT guest_booking_sessions_token_hash_key UNIQUE (token_hash);


--
-- Name: guest_email_challenges guest_email_challenges_id_email_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_email_challenges
    ADD CONSTRAINT guest_email_challenges_id_email_key UNIQUE (id, email);


--
-- Name: guest_email_challenges guest_email_challenges_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_email_challenges
    ADD CONSTRAINT guest_email_challenges_pkey PRIMARY KEY (id);


--
-- Name: member_consents member_consents_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.member_consents
    ADD CONSTRAINT member_consents_pkey PRIMARY KEY (member_id, document_type, document_version);


--
-- Name: members members_email_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_email_key UNIQUE (email);


--
-- Name: members members_google_subject_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_google_subject_key UNIQUE (google_subject);


--
-- Name: members members_id_role_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_id_role_key UNIQUE (id, role);


--
-- Name: members members_kakao_subject_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_kakao_subject_key UNIQUE (kakao_subject);


--
-- Name: members members_login_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_login_id_key UNIQUE (login_id);


--
-- Name: members members_naver_subject_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_naver_subject_key UNIQUE (naver_subject);


--
-- Name: members members_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.members
    ADD CONSTRAINT members_pkey PRIMARY KEY (id);


--
-- Name: notices notices_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notices
    ADD CONSTRAINT notices_pkey PRIMARY KEY (id);


--
-- Name: passenger_events passenger_events_passenger_id_event_type_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_passenger_id_event_type_key UNIQUE (passenger_id, event_type);


--
-- Name: passenger_events passenger_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_pkey PRIMARY KEY (id);


--
-- Name: passengers passengers_id_reservation_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passengers
    ADD CONSTRAINT passengers_id_reservation_id_key UNIQUE (id, reservation_id);


--
-- Name: passengers passengers_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passengers
    ADD CONSTRAINT passengers_pkey PRIMARY KEY (id);


--
-- Name: passengers passengers_ticket_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passengers
    ADD CONSTRAINT passengers_ticket_number_key UNIQUE (ticket_number);


--
-- Name: payments payments_idempotency_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_idempotency_key_key UNIQUE (idempotency_key);


--
-- Name: payments payments_order_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_order_number_key UNIQUE (order_number);


--
-- Name: payments payments_payment_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_payment_key_key UNIQUE (payment_key);


--
-- Name: payments payments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_pkey PRIMARY KEY (id);


--
-- Name: placement_jobs placement_jobs_id_voyage_stop_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_id_voyage_stop_id_key UNIQUE (id, voyage_stop_id);


--
-- Name: placement_jobs placement_jobs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_pkey PRIMARY KEY (id);


--
-- Name: placement_jobs placement_jobs_request_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_request_key_key UNIQUE (request_key);


--
-- Name: placement_plans placement_plans_id_voyage_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_id_voyage_id_key UNIQUE (id, voyage_id);


--
-- Name: placement_plans placement_plans_id_voyage_id_vessel_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_id_voyage_id_vessel_id_key UNIQUE (id, voyage_id, vessel_id);


--
-- Name: placement_plans placement_plans_id_voyage_stop_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_id_voyage_stop_id_key UNIQUE (id, voyage_stop_id);


--
-- Name: placement_plans placement_plans_job_id_candidate_rank_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_job_id_candidate_rank_key UNIQUE (job_id, candidate_rank);


--
-- Name: placement_plans placement_plans_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_pkey PRIMARY KEY (id);


--
-- Name: placement_plans placement_plans_voyage_stop_id_version_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_voyage_stop_id_version_key UNIQUE (voyage_stop_id, version);


--
-- Name: plate_logs plate_logs_id_voyage_stop_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_id_voyage_stop_id_key UNIQUE (id, voyage_stop_id);


--
-- Name: plate_logs plate_logs_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_pkey PRIMARY KEY (id);


--
-- Name: plate_logs plate_logs_recognition_session_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_recognition_session_id_key UNIQUE (recognition_session_id);


--
-- Name: ports ports_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ports
    ADD CONSTRAINT ports_pkey PRIMARY KEY (id);


--
-- Name: ports ports_port_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.ports
    ADD CONSTRAINT ports_port_code_key UNIQUE (port_code);


--
-- Name: refresh_sessions refresh_sessions_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_sessions
    ADD CONSTRAINT refresh_sessions_pkey PRIMARY KEY (id);


--
-- Name: refresh_sessions refresh_sessions_token_hash_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_sessions
    ADD CONSTRAINT refresh_sessions_token_hash_key UNIQUE (token_hash);


--
-- Name: refunds refunds_idempotency_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refunds
    ADD CONSTRAINT refunds_idempotency_key_key UNIQUE (idempotency_key);


--
-- Name: refunds refunds_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refunds
    ADD CONSTRAINT refunds_pkey PRIMARY KEY (id);


--
-- Name: refunds refunds_refund_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refunds
    ADD CONSTRAINT refunds_refund_key_key UNIQUE (refund_key);


--
-- Name: reservation_vehicles reservation_vehicles_id_voyage_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_id_voyage_id_key UNIQUE (id, voyage_id);


--
-- Name: reservation_vehicles reservation_vehicles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_pkey PRIMARY KEY (id);


--
-- Name: reservations reservations_id_booker_email_booker_type_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_id_booker_email_booker_type_key UNIQUE (id, booker_email, booker_type);


--
-- Name: reservations reservations_id_voyage_id_booker_type_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_id_voyage_id_booker_type_key UNIQUE (id, voyage_id, booker_type);


--
-- Name: reservations reservations_id_voyage_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_id_voyage_id_key UNIQUE (id, voyage_id);


--
-- Name: reservations reservations_id_voyage_id_member_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_id_voyage_id_member_id_key UNIQUE (id, voyage_id, member_id);


--
-- Name: reservations reservations_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_pkey PRIMARY KEY (id);


--
-- Name: reservations reservations_reservation_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_reservation_number_key UNIQUE (reservation_number);


--
-- Name: reservations reservations_round_trip_root_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_round_trip_root_id_key UNIQUE (round_trip_root_id);


--
-- Name: resources resources_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.resources
    ADD CONSTRAINT resources_pkey PRIMARY KEY (id);


--
-- Name: stop_assignments stop_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stop_assignments
    ADD CONSTRAINT stop_assignments_pkey PRIMARY KEY (id);


--
-- Name: unplaced_vehicles unplaced_vehicles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.unplaced_vehicles
    ADD CONSTRAINT unplaced_vehicles_pkey PRIMARY KEY (placement_plan_id, reservation_vehicle_id);


--
-- Name: vehicle_events vehicle_events_idempotency_key_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_idempotency_key_key UNIQUE (idempotency_key);


--
-- Name: vehicle_events vehicle_events_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_pkey PRIMARY KEY (id);


--
-- Name: vehicle_models vehicle_models_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_models
    ADD CONSTRAINT vehicle_models_pkey PRIMARY KEY (id);


--
-- Name: vehicle_placements vehicle_placements_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_placements
    ADD CONSTRAINT vehicle_placements_pkey PRIMARY KEY (id);


--
-- Name: vehicle_placements vehicle_placements_placement_plan_id_reservation_vehicle_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_placements
    ADD CONSTRAINT vehicle_placements_placement_plan_id_reservation_vehicle_id_key UNIQUE (placement_plan_id, reservation_vehicle_id);


--
-- Name: vehicles vehicles_id_member_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_id_member_id_key UNIQUE (id, member_id);


--
-- Name: vehicles vehicles_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_pkey PRIMARY KEY (id);


--
-- Name: vessel_assignments vessel_assignments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_assignments
    ADD CONSTRAINT vessel_assignments_pkey PRIMARY KEY (id);


--
-- Name: vessel_decks vessel_decks_id_vessel_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_decks
    ADD CONSTRAINT vessel_decks_id_vessel_id_key UNIQUE (id, vessel_id);


--
-- Name: vessel_decks vessel_decks_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_decks
    ADD CONSTRAINT vessel_decks_pkey PRIMARY KEY (id);


--
-- Name: vessel_decks vessel_decks_vessel_id_deck_name_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_decks
    ADD CONSTRAINT vessel_decks_vessel_id_deck_name_key UNIQUE (vessel_id, deck_name);


--
-- Name: vessels vessels_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessels
    ADD CONSTRAINT vessels_pkey PRIMARY KEY (id);


--
-- Name: vessels vessels_registration_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessels
    ADD CONSTRAINT vessels_registration_number_key UNIQUE (registration_number);


--
-- Name: vessels vessels_vessel_code_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessels
    ADD CONSTRAINT vessels_vessel_code_key UNIQUE (vessel_code);


--
-- Name: voyage_segments voyage_segments_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_segments
    ADD CONSTRAINT voyage_segments_pkey PRIMARY KEY (id);


--
-- Name: voyage_segments voyage_segments_voyage_id_segment_order_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_segments
    ADD CONSTRAINT voyage_segments_voyage_id_segment_order_key UNIQUE (voyage_id, segment_order);


--
-- Name: voyage_stops voyage_stops_id_port_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_id_port_id_key UNIQUE (id, port_id);


--
-- Name: voyage_stops voyage_stops_id_voyage_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_id_voyage_id_key UNIQUE (id, voyage_id);


--
-- Name: voyage_stops voyage_stops_id_voyage_id_stop_order_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_id_voyage_id_stop_order_key UNIQUE (id, voyage_id, stop_order);


--
-- Name: voyage_stops voyage_stops_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_pkey PRIMARY KEY (id);


--
-- Name: voyage_stops voyage_stops_voyage_id_stop_order_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_voyage_id_stop_order_key UNIQUE (voyage_id, stop_order);


--
-- Name: voyages voyages_id_vessel_id_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyages
    ADD CONSTRAINT voyages_id_vessel_id_key UNIQUE (id, vessel_id);


--
-- Name: voyages voyages_pkey; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyages
    ADD CONSTRAINT voyages_pkey PRIMARY KEY (id);


--
-- Name: voyages voyages_voyage_number_key; Type: CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyages
    ADD CONSTRAINT voyages_voyage_number_key UNIQUE (voyage_number);


--
-- Name: access_audits_target_at_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX access_audits_target_at_ix ON public.access_audits USING btree (target_member_id, created_at DESC);


--
-- Name: attachments_notice_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX attachments_notice_ix ON public.attachments USING btree (notice_id) WHERE (deleted_at IS NULL);


--
-- Name: attachments_resource_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX attachments_resource_ix ON public.attachments USING btree (resource_id) WHERE (deleted_at IS NULL);


--
-- Name: fares_active_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX fares_active_uq ON public.fares USING btree (departure_port_id, arrival_port_id, fare_type, category) WHERE ((status)::text = 'ACTIVE'::text);


--
-- Name: guest_booking_sessions_reservation_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX guest_booking_sessions_reservation_ix ON public.guest_booking_sessions USING btree (reservation_id, expires_at);


--
-- Name: guest_email_challenges_member_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX guest_email_challenges_member_ix ON public.guest_email_challenges USING btree (member_id, created_at DESC) WHERE (member_id IS NOT NULL);


--
-- Name: guest_email_challenges_scope_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX guest_email_challenges_scope_ix ON public.guest_email_challenges USING btree (purpose, email, created_at DESC);


--
-- Name: members_email_ci_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX members_email_ci_uq ON public.members USING btree (lower((email)::text));


--
-- Name: members_login_ci_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX members_login_ci_uq ON public.members USING btree (lower((login_id)::text));


--
-- Name: members_resident_pending_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX members_resident_pending_ix ON public.members USING btree (((island_resident_application ->> 'submittedAt'::text)), id) WHERE ((island_resident_application ->> 'status'::text) = 'PENDING'::text);


--
-- Name: passengers_reservation_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX passengers_reservation_ix ON public.passengers USING btree (reservation_id);


--
-- Name: payments_reservation_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX payments_reservation_ix ON public.payments USING btree (reservation_id);


--
-- Name: payments_settled_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX payments_settled_uq ON public.payments USING btree (reservation_id) WHERE (((purpose)::text = 'INITIAL'::text) AND ((status)::text = ANY ((ARRAY['PAID'::character varying, 'PARTIALLY_REFUNDED'::character varying, 'REFUNDED'::character varying])::text[])));


--
-- Name: placement_jobs_queue_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX placement_jobs_queue_ix ON public.placement_jobs USING btree (requested_at, id) WHERE ((status)::text = 'QUEUED'::text);


--
-- Name: placement_plans_approved_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX placement_plans_approved_uq ON public.placement_plans USING btree (voyage_stop_id) WHERE ((status)::text = 'APPROVED'::text);


--
-- Name: placement_plans_virtual_preview_id_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX placement_plans_virtual_preview_id_uq ON public.placement_plans USING btree (((input_snapshot ->> 'previewId'::text))) WHERE (((execution_mode)::text = 'VIRTUAL'::text) AND ((input_snapshot ->> 'previewId'::text) IS NOT NULL));


--
-- Name: plate_logs_stop_at_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX plate_logs_stop_at_ix ON public.plate_logs USING btree (voyage_stop_id, recognized_at DESC);


--
-- Name: refresh_sessions_member_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX refresh_sessions_member_ix ON public.refresh_sessions USING btree (member_id);


--
-- Name: refunds_payment_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX refunds_payment_ix ON public.refunds USING btree (payment_id);


--
-- Name: reservation_vehicles_one_per_booking_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX reservation_vehicles_one_per_booking_uq ON public.reservation_vehicles USING btree (reservation_id);


--
-- Name: reservation_vehicles_plate_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reservation_vehicles_plate_ix ON public.reservation_vehicles USING btree (voyage_id, plate_number);


--
-- Name: reservation_vehicles_reservation_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reservation_vehicles_reservation_ix ON public.reservation_vehicles USING btree (reservation_id);


--
-- Name: reservations_expiry_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reservations_expiry_ix ON public.reservations USING btree (expires_at) WHERE ((status)::text = 'PENDING'::text);


--
-- Name: reservations_member_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reservations_member_ix ON public.reservations USING btree (member_id, created_at DESC);


--
-- Name: reservations_placement_preview_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX reservations_placement_preview_uq ON public.reservations USING btree (((fare_snapshot ->> 'placementPreviewId'::text))) WHERE ((fare_snapshot ->> 'placementPreviewId'::text) IS NOT NULL);


--
-- Name: reservations_voyage_range_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX reservations_voyage_range_ix ON public.reservations USING btree (voyage_id, boarding_stop_order, alighting_stop_order);


--
-- Name: stop_assignments_active_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX stop_assignments_active_uq ON public.stop_assignments USING btree (member_id, voyage_stop_id) WHERE (ended_at IS NULL);


--
-- Name: vehicle_events_once_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vehicle_events_once_uq ON public.vehicle_events USING btree (reservation_vehicle_id, event_type) WHERE ((event_type)::text = ANY ((ARRAY['CHECK_IN'::character varying, 'LOAD'::character varying, 'UNLOAD'::character varying])::text[]));


--
-- Name: vehicle_events_vehicle_at_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX vehicle_events_vehicle_at_ix ON public.vehicle_events USING btree (reservation_vehicle_id, occurred_at DESC);


--
-- Name: vehicles_active_plate_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vehicles_active_plate_uq ON public.vehicles USING btree (member_id, plate_number) WHERE (deleted_at IS NULL);


--
-- Name: vehicles_active_whitelist_plate_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vehicles_active_whitelist_plate_uq ON public.vehicles USING btree (plate_number) WHERE (whitelist_enabled AND (deleted_at IS NULL));


--
-- Name: vehicles_lookup_plate_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX vehicles_lookup_plate_ix ON public.vehicles USING btree (plate_number) WHERE (deleted_at IS NULL);


--
-- Name: vehicles_mock_plate_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vehicles_mock_plate_uq ON public.vehicles USING btree (plate_number) WHERE (((registration_source)::text = 'MOCK_API'::text) AND (deleted_at IS NULL));


--
-- Name: vehicles_primary_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vehicles_primary_uq ON public.vehicles USING btree (member_id) WHERE (is_primary AND (deleted_at IS NULL));


--
-- Name: vessel_assignments_active_uq; Type: INDEX; Schema: public; Owner: -
--

CREATE UNIQUE INDEX vessel_assignments_active_uq ON public.vessel_assignments USING btree (member_id, vessel_id) WHERE (ended_at IS NULL);


--
-- Name: voyage_stops_port_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX voyage_stops_port_ix ON public.voyage_stops USING btree (port_id, voyage_id);


--
-- Name: voyages_date_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX voyages_date_ix ON public.voyages USING btree (operation_date, id);


--
-- Name: voyages_vessel_date_ix; Type: INDEX; Schema: public; Owner: -
--

CREATE INDEX voyages_vessel_date_ix ON public.voyages USING btree (vessel_id, operation_date);


--
-- Name: voyages booking_online_deadline; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER booking_online_deadline BEFORE INSERT OR UPDATE OF scheduled_departure_at, online_booking_closes_at ON public.voyages FOR EACH ROW EXECUTE FUNCTION public.set_booking_online_deadline();


--
-- Name: placement_plans booking_placement_approval; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER booking_placement_approval BEFORE INSERT OR UPDATE OF status ON public.placement_plans FOR EACH ROW EXECUTE FUNCTION public.check_booking_placement_approval();


--
-- Name: voyage_segments booking_protection_release; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER booking_protection_release BEFORE UPDATE OF whitelist_released_at, island_resident_released_at ON public.voyage_segments FOR EACH ROW EXECUTE FUNCTION public.record_booking_protection_release();


--
-- Name: reservations reservation_status_placement_revision; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER reservation_status_placement_revision AFTER UPDATE OF status, expires_at ON public.reservations FOR EACH ROW WHEN ((((old.status)::text IS DISTINCT FROM (new.status)::text) OR (old.expires_at IS DISTINCT FROM new.expires_at))) EXECUTE FUNCTION public.bump_booking_placement_revision();


--
-- Name: reservation_vehicles reservation_vehicle_change_space_hold; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER reservation_vehicle_change_space_hold BEFORE INSERT OR UPDATE OF status, weight_kg, actual_weight_kg, length_mm, width_mm, height_mm, vehicle_type, vehicle_id, plate_number, allocated_space_pool, actual_position ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.guard_booking_vehicle_change_space();


--
-- Name: reservation_vehicles reservation_vehicle_large_segment_limit; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER reservation_vehicle_large_segment_limit BEFORE INSERT OR UPDATE OF status, vehicle_type, weight_kg, vehicle_id, whitelist_vehicle_id ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.enforce_booking_large_vehicle_limit();


--
-- Name: reservation_vehicles reservation_vehicle_placement_revision; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER reservation_vehicle_placement_revision AFTER INSERT OR DELETE OR UPDATE OF status, actual_weight_kg, actual_position, allocated_space_pool, length_mm, width_mm, height_mm, weight_kg ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.bump_booking_placement_revision();


--
-- Name: reservation_vehicles reservation_vehicle_whitelist_identity; Type: TRIGGER; Schema: public; Owner: -
--

CREATE TRIGGER reservation_vehicle_whitelist_identity BEFORE INSERT OR UPDATE OF whitelist_vehicle_id, whitelist_verified_at, allocated_space_pool, plate_number ON public.reservation_vehicles FOR EACH ROW EXECUTE FUNCTION public.check_whitelist_booking_vehicle();


--
-- Name: access_audits access_audits_actor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.access_audits
    ADD CONSTRAINT access_audits_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.members(id);


--
-- Name: access_audits access_audits_target_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.access_audits
    ADD CONSTRAINT access_audits_target_member_id_fkey FOREIGN KEY (target_member_id) REFERENCES public.members(id);


--
-- Name: attachments attachments_notice_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attachments
    ADD CONSTRAINT attachments_notice_id_fkey FOREIGN KEY (notice_id) REFERENCES public.notices(id);


--
-- Name: attachments attachments_resource_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attachments
    ADD CONSTRAINT attachments_resource_id_fkey FOREIGN KEY (resource_id) REFERENCES public.resources(id);


--
-- Name: attachments attachments_uploader_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.attachments
    ADD CONSTRAINT attachments_uploader_id_fkey FOREIGN KEY (uploader_id) REFERENCES public.members(id);


--
-- Name: faqs faqs_author_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.faqs
    ADD CONSTRAINT faqs_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.members(id);


--
-- Name: fares fares_arrival_port_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.fares
    ADD CONSTRAINT fares_arrival_port_id_fkey FOREIGN KEY (arrival_port_id) REFERENCES public.ports(id);


--
-- Name: fares fares_departure_port_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.fares
    ADD CONSTRAINT fares_departure_port_id_fkey FOREIGN KEY (departure_port_id) REFERENCES public.ports(id);


--
-- Name: guest_booking_sessions guest_booking_sessions_email_challenge_id_email_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_booking_sessions
    ADD CONSTRAINT guest_booking_sessions_email_challenge_id_email_fkey FOREIGN KEY (email_challenge_id, email) REFERENCES public.guest_email_challenges(id, email);


--
-- Name: guest_booking_sessions guest_booking_sessions_reservation_id_email_booker_type_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_booking_sessions
    ADD CONSTRAINT guest_booking_sessions_reservation_id_email_booker_type_fkey FOREIGN KEY (reservation_id, email, booker_type) REFERENCES public.reservations(id, booker_email, booker_type);


--
-- Name: guest_email_challenges guest_email_challenges_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_email_challenges
    ADD CONSTRAINT guest_email_challenges_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: guest_email_challenges guest_email_challenges_reservation_id_email_booker_type_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.guest_email_challenges
    ADD CONSTRAINT guest_email_challenges_reservation_id_email_booker_type_fkey FOREIGN KEY (reservation_id, email, booker_type) REFERENCES public.reservations(id, booker_email, booker_type);


--
-- Name: member_consents member_consents_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.member_consents
    ADD CONSTRAINT member_consents_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: notices notices_author_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notices
    ADD CONSTRAINT notices_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.members(id);


--
-- Name: notices notices_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.notices
    ADD CONSTRAINT notices_voyage_id_fkey FOREIGN KEY (voyage_id) REFERENCES public.voyages(id);


--
-- Name: passenger_events passenger_events_actor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.members(id);


--
-- Name: passenger_events passenger_events_passenger_id_reservation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_passenger_id_reservation_id_fkey FOREIGN KEY (passenger_id, reservation_id) REFERENCES public.passengers(id, reservation_id);


--
-- Name: passenger_events passenger_events_reservation_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_reservation_id_voyage_id_fkey FOREIGN KEY (reservation_id, voyage_id) REFERENCES public.reservations(id, voyage_id);


--
-- Name: passenger_events passenger_events_voyage_stop_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passenger_events
    ADD CONSTRAINT passenger_events_voyage_stop_id_voyage_id_fkey FOREIGN KEY (voyage_stop_id, voyage_id) REFERENCES public.voyage_stops(id, voyage_id);


--
-- Name: passengers passengers_fare_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passengers
    ADD CONSTRAINT passengers_fare_id_fkey FOREIGN KEY (fare_id) REFERENCES public.fares(id);


--
-- Name: passengers passengers_reservation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.passengers
    ADD CONSTRAINT passengers_reservation_id_fkey FOREIGN KEY (reservation_id) REFERENCES public.reservations(id);


--
-- Name: payments payments_reservation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.payments
    ADD CONSTRAINT payments_reservation_id_fkey FOREIGN KEY (reservation_id) REFERENCES public.reservations(id);


--
-- Name: placement_jobs placement_jobs_previous_plan_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_previous_plan_id_voyage_id_fkey FOREIGN KEY (previous_plan_id, voyage_id) REFERENCES public.placement_plans(id, voyage_id);


--
-- Name: placement_jobs placement_jobs_requested_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_requested_by_fkey FOREIGN KEY (requested_by) REFERENCES public.members(id);


--
-- Name: placement_jobs placement_jobs_voyage_stop_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_jobs
    ADD CONSTRAINT placement_jobs_voyage_stop_id_voyage_id_fkey FOREIGN KEY (voyage_stop_id, voyage_id) REFERENCES public.voyage_stops(id, voyage_id);


--
-- Name: placement_plans placement_plans_approved_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_approved_by_fkey FOREIGN KEY (approved_by) REFERENCES public.members(id);


--
-- Name: placement_plans placement_plans_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.members(id);


--
-- Name: placement_plans placement_plans_job_id_voyage_stop_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_job_id_voyage_stop_id_fkey FOREIGN KEY (job_id, voyage_stop_id) REFERENCES public.placement_jobs(id, voyage_stop_id);


--
-- Name: placement_plans placement_plans_previous_plan_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_previous_plan_id_voyage_id_fkey FOREIGN KEY (previous_plan_id, voyage_id) REFERENCES public.placement_plans(id, voyage_id);


--
-- Name: placement_plans placement_plans_rejected_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_rejected_by_fkey FOREIGN KEY (rejected_by) REFERENCES public.members(id);


--
-- Name: placement_plans placement_plans_voyage_id_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_voyage_id_vessel_id_fkey FOREIGN KEY (voyage_id, vessel_id) REFERENCES public.voyages(id, vessel_id);


--
-- Name: placement_plans placement_plans_voyage_stop_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.placement_plans
    ADD CONSTRAINT placement_plans_voyage_stop_id_voyage_id_fkey FOREIGN KEY (voyage_stop_id, voyage_id) REFERENCES public.voyage_stops(id, voyage_id);


--
-- Name: plate_logs plate_logs_corrected_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_corrected_by_fkey FOREIGN KEY (corrected_by) REFERENCES public.members(id);


--
-- Name: plate_logs plate_logs_matched_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_matched_by_fkey FOREIGN KEY (matched_by) REFERENCES public.members(id);


--
-- Name: plate_logs plate_logs_port_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_port_id_fkey FOREIGN KEY (port_id) REFERENCES public.ports(id);


--
-- Name: plate_logs plate_logs_reservation_vehicle_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_reservation_vehicle_id_voyage_id_fkey FOREIGN KEY (reservation_vehicle_id, voyage_id) REFERENCES public.reservation_vehicles(id, voyage_id);


--
-- Name: plate_logs plate_logs_voyage_stop_id_port_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_voyage_stop_id_port_id_fkey FOREIGN KEY (voyage_stop_id, port_id) REFERENCES public.voyage_stops(id, port_id);


--
-- Name: plate_logs plate_logs_voyage_stop_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.plate_logs
    ADD CONSTRAINT plate_logs_voyage_stop_id_voyage_id_fkey FOREIGN KEY (voyage_stop_id, voyage_id) REFERENCES public.voyage_stops(id, voyage_id);


--
-- Name: refresh_sessions refresh_sessions_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refresh_sessions
    ADD CONSTRAINT refresh_sessions_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: refunds refunds_payment_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refunds
    ADD CONSTRAINT refunds_payment_id_fkey FOREIGN KEY (payment_id) REFERENCES public.payments(id);


--
-- Name: refunds refunds_requested_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.refunds
    ADD CONSTRAINT refunds_requested_by_fkey FOREIGN KEY (requested_by) REFERENCES public.members(id);


--
-- Name: reservation_vehicles reservation_vehicles_driver_passenger_id_reservation_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_driver_passenger_id_reservation_id_fkey FOREIGN KEY (driver_passenger_id, reservation_id) REFERENCES public.passengers(id, reservation_id);


--
-- Name: reservation_vehicles reservation_vehicles_fare_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_fare_id_fkey FOREIGN KEY (fare_id) REFERENCES public.fares(id);


--
-- Name: reservation_vehicles reservation_vehicles_reservation_id_voyage_id_booker_type_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_reservation_id_voyage_id_booker_type_fkey FOREIGN KEY (reservation_id, voyage_id, booker_type) REFERENCES public.reservations(id, voyage_id, booker_type) DEFERRABLE;


--
-- Name: reservation_vehicles reservation_vehicles_reservation_id_voyage_id_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_reservation_id_voyage_id_member_id_fkey FOREIGN KEY (reservation_id, voyage_id, member_id) REFERENCES public.reservations(id, voyage_id, member_id) DEFERRABLE;


--
-- Name: reservation_vehicles reservation_vehicles_vehicle_id_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_vehicle_id_member_id_fkey FOREIGN KEY (vehicle_id, member_id) REFERENCES public.vehicles(id, member_id);


--
-- Name: reservation_vehicles reservation_vehicles_vehicle_model_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_vehicle_model_id_fkey FOREIGN KEY (vehicle_model_id) REFERENCES public.vehicle_models(id);


--
-- Name: reservation_vehicles reservation_vehicles_whitelist_vehicle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservation_vehicles
    ADD CONSTRAINT reservation_vehicles_whitelist_vehicle_id_fkey FOREIGN KEY (whitelist_vehicle_id) REFERENCES public.vehicles(id);


--
-- Name: reservations reservations_alighting_stop_id_voyage_id_alighting_stop_or_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_alighting_stop_id_voyage_id_alighting_stop_or_fkey FOREIGN KEY (alighting_stop_id, voyage_id, alighting_stop_order) REFERENCES public.voyage_stops(id, voyage_id, stop_order);


--
-- Name: reservations reservations_boarding_stop_id_voyage_id_boarding_stop_orde_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_boarding_stop_id_voyage_id_boarding_stop_orde_fkey FOREIGN KEY (boarding_stop_id, voyage_id, boarding_stop_order) REFERENCES public.voyage_stops(id, voyage_id, stop_order);


--
-- Name: reservations reservations_created_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_created_by_fkey FOREIGN KEY (created_by) REFERENCES public.members(id);


--
-- Name: reservations reservations_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: reservations reservations_resident_verified_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_resident_verified_by_fkey FOREIGN KEY (resident_verified_by) REFERENCES public.members(id);


--
-- Name: reservations reservations_round_trip_root_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_round_trip_root_id_fkey FOREIGN KEY (round_trip_root_id) REFERENCES public.reservations(id);


--
-- Name: reservations reservations_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.reservations
    ADD CONSTRAINT reservations_voyage_id_fkey FOREIGN KEY (voyage_id) REFERENCES public.voyages(id);


--
-- Name: resources resources_author_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.resources
    ADD CONSTRAINT resources_author_id_fkey FOREIGN KEY (author_id) REFERENCES public.members(id);


--
-- Name: stop_assignments stop_assignments_assigned_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stop_assignments
    ADD CONSTRAINT stop_assignments_assigned_by_fkey FOREIGN KEY (assigned_by) REFERENCES public.members(id);


--
-- Name: stop_assignments stop_assignments_member_id_active_role_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stop_assignments
    ADD CONSTRAINT stop_assignments_member_id_active_role_fkey FOREIGN KEY (member_id, active_role) REFERENCES public.members(id, role);


--
-- Name: stop_assignments stop_assignments_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stop_assignments
    ADD CONSTRAINT stop_assignments_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: stop_assignments stop_assignments_voyage_stop_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.stop_assignments
    ADD CONSTRAINT stop_assignments_voyage_stop_id_fkey FOREIGN KEY (voyage_stop_id) REFERENCES public.voyage_stops(id);


--
-- Name: unplaced_vehicles unplaced_vehicles_placement_plan_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.unplaced_vehicles
    ADD CONSTRAINT unplaced_vehicles_placement_plan_id_voyage_id_fkey FOREIGN KEY (placement_plan_id, voyage_id) REFERENCES public.placement_plans(id, voyage_id);


--
-- Name: unplaced_vehicles unplaced_vehicles_reservation_vehicle_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.unplaced_vehicles
    ADD CONSTRAINT unplaced_vehicles_reservation_vehicle_id_voyage_id_fkey FOREIGN KEY (reservation_vehicle_id, voyage_id) REFERENCES public.reservation_vehicles(id, voyage_id);


--
-- Name: vehicle_events vehicle_events_actor_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES public.members(id);


--
-- Name: vehicle_events vehicle_events_placement_plan_id_reservation_vehicle_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_placement_plan_id_reservation_vehicle_id_fkey FOREIGN KEY (placement_plan_id, reservation_vehicle_id) REFERENCES public.vehicle_placements(placement_plan_id, reservation_vehicle_id);


--
-- Name: vehicle_events vehicle_events_placement_plan_id_voyage_stop_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_placement_plan_id_voyage_stop_id_fkey FOREIGN KEY (placement_plan_id, voyage_stop_id) REFERENCES public.placement_plans(id, voyage_stop_id);


--
-- Name: vehicle_events vehicle_events_plate_log_id_voyage_stop_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_plate_log_id_voyage_stop_id_fkey FOREIGN KEY (plate_log_id, voyage_stop_id) REFERENCES public.plate_logs(id, voyage_stop_id);


--
-- Name: vehicle_events vehicle_events_reservation_vehicle_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_reservation_vehicle_id_voyage_id_fkey FOREIGN KEY (reservation_vehicle_id, voyage_id) REFERENCES public.reservation_vehicles(id, voyage_id);


--
-- Name: vehicle_events vehicle_events_voyage_stop_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_events
    ADD CONSTRAINT vehicle_events_voyage_stop_id_voyage_id_fkey FOREIGN KEY (voyage_stop_id, voyage_id) REFERENCES public.voyage_stops(id, voyage_id);


--
-- Name: vehicle_placements vehicle_placements_placement_plan_id_voyage_id_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_placements
    ADD CONSTRAINT vehicle_placements_placement_plan_id_voyage_id_vessel_id_fkey FOREIGN KEY (placement_plan_id, voyage_id, vessel_id) REFERENCES public.placement_plans(id, voyage_id, vessel_id);


--
-- Name: vehicle_placements vehicle_placements_reservation_vehicle_id_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_placements
    ADD CONSTRAINT vehicle_placements_reservation_vehicle_id_voyage_id_fkey FOREIGN KEY (reservation_vehicle_id, voyage_id) REFERENCES public.reservation_vehicles(id, voyage_id);


--
-- Name: vehicle_placements vehicle_placements_vessel_deck_id_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicle_placements
    ADD CONSTRAINT vehicle_placements_vessel_deck_id_vessel_id_fkey FOREIGN KEY (vessel_deck_id, vessel_id) REFERENCES public.vessel_decks(id, vessel_id);


--
-- Name: vehicles vehicles_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: vehicles vehicles_vehicle_model_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vehicles
    ADD CONSTRAINT vehicles_vehicle_model_id_fkey FOREIGN KEY (vehicle_model_id) REFERENCES public.vehicle_models(id);


--
-- Name: vessel_assignments vessel_assignments_assigned_by_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_assignments
    ADD CONSTRAINT vessel_assignments_assigned_by_fkey FOREIGN KEY (assigned_by) REFERENCES public.members(id);


--
-- Name: vessel_assignments vessel_assignments_member_id_active_role_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_assignments
    ADD CONSTRAINT vessel_assignments_member_id_active_role_fkey FOREIGN KEY (member_id, active_role) REFERENCES public.members(id, role);


--
-- Name: vessel_assignments vessel_assignments_member_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_assignments
    ADD CONSTRAINT vessel_assignments_member_id_fkey FOREIGN KEY (member_id) REFERENCES public.members(id);


--
-- Name: vessel_assignments vessel_assignments_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_assignments
    ADD CONSTRAINT vessel_assignments_vessel_id_fkey FOREIGN KEY (vessel_id) REFERENCES public.vessels(id);


--
-- Name: vessel_decks vessel_decks_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.vessel_decks
    ADD CONSTRAINT vessel_decks_vessel_id_fkey FOREIGN KEY (vessel_id) REFERENCES public.vessels(id);


--
-- Name: voyage_segments voyage_segments_arrival_stop_id_voyage_id_arrival_order_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_segments
    ADD CONSTRAINT voyage_segments_arrival_stop_id_voyage_id_arrival_order_fkey FOREIGN KEY (arrival_stop_id, voyage_id, arrival_order) REFERENCES public.voyage_stops(id, voyage_id, stop_order);


--
-- Name: voyage_segments voyage_segments_departure_stop_id_voyage_id_segment_order_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_segments
    ADD CONSTRAINT voyage_segments_departure_stop_id_voyage_id_segment_order_fkey FOREIGN KEY (departure_stop_id, voyage_id, segment_order) REFERENCES public.voyage_stops(id, voyage_id, stop_order);


--
-- Name: voyage_segments voyage_segments_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_segments
    ADD CONSTRAINT voyage_segments_voyage_id_fkey FOREIGN KEY (voyage_id) REFERENCES public.voyages(id);


--
-- Name: voyage_stops voyage_stops_port_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_port_id_fkey FOREIGN KEY (port_id) REFERENCES public.ports(id);


--
-- Name: voyage_stops voyage_stops_voyage_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyage_stops
    ADD CONSTRAINT voyage_stops_voyage_id_fkey FOREIGN KEY (voyage_id) REFERENCES public.voyages(id);


--
-- Name: voyages voyages_vessel_id_fkey; Type: FK CONSTRAINT; Schema: public; Owner: -
--

ALTER TABLE ONLY public.voyages
    ADD CONSTRAINT voyages_vessel_id_fkey FOREIGN KEY (vessel_id) REFERENCES public.vessels(id);


--
-- PostgreSQL database dump complete
--



SET search_path=public,pg_catalog;
SET TIME ZONE 'Asia/Seoul';

SET LOCAL lock_timeout = '5s';

ALTER TABLE notices ADD COLUMN IF NOT EXISTS translations jsonb NOT NULL DEFAULT '{}';
ALTER TABLE faqs ADD COLUMN IF NOT EXISTS translations jsonb NOT NULL DEFAULT '{}';
ALTER TABLE resources ADD COLUMN IF NOT EXISTS translations jsonb NOT NULL DEFAULT '{}';

CREATE OR REPLACE FUNCTION rampway_content_text(translations jsonb, locale text, field text, original text)
RETURNS text LANGUAGE sql IMMUTABLE PARALLEL SAFE AS $$
    SELECT coalesce(
        CASE WHEN locale <> 'ko' THEN CASE WHEN translations -> locale ->> field ~ '[^[:space:]]' THEN translations -> locale ->> field END END,
        CASE WHEN original ~ '[^[:space:]]' THEN original END,
        CASE WHEN translations -> 'ko' ->> field ~ '[^[:space:]]' THEN translations -> 'ko' ->> field END,
        CASE WHEN translations -> 'en' ->> field ~ '[^[:space:]]' THEN translations -> 'en' ->> field END,
        original
    )
$$;



-- Synthetic test data, no external payment or email calls.
INSERT INTO members(id,login_id,password_hash,name,email,phone_number,email_verified_at)
SELECT 100000+i,'ramp_test_'||i,'!DISABLED_TEST_LOGIN','테스트회원'||i,'ramp-test-'||i||'@example.invalid','01000000000',now() FROM generate_series(1,10000-(SELECT count(*)::int FROM members)) i;
INSERT INTO member_consents(member_id,document_type,document_version) SELECT id,d,'TEST' FROM members CROSS JOIN (VALUES ('TERMS'),('PRIVACY')) x(d);
INSERT INTO refresh_sessions(member_id,token_hash,created_at,expires_at,revoked_at) SELECT id,md5('test-refresh-'||id),now()-interval '2 days',now()-interval '1 day',now()-interval '1 day' FROM members;
INSERT INTO voyages(id,vessel_id,voyage_number,operation_date,scheduled_departure_at,scheduled_arrival_at,status)
SELECT 100000+i,1,CASE WHEN i<=12 THEN 'TEST-'||lpad(i::text,2,'0') ELSE 'DUMMY-'||i END,current_date+(i-1)/4, current_date+(i-1)/4+ (ARRAY[time '07:50',time '10:30',time '12:40',time '15:20'])[(i-1)%4+1],current_date+(i-1)/4+(ARRAY[time '07:50',time '10:30',time '12:40',time '15:20'])[(i-1)%4+1]+interval '140 minutes',CASE WHEN i<=12 THEN 'BOARDING' ELSE 'SCHEDULED' END FROM generate_series(1,1460) i;
INSERT INTO voyage_stops(id,voyage_id,port_id,stop_order,scheduled_arrival_at,scheduled_departure_at,boarding_allowed,alighting_allowed,reservation_deadline_at,boarding_deadline_at,status)
SELECT (v.id-100000)*10+j,v.id,CASE WHEN (v.id-100001)%2=0 THEN j ELSE 6-j END,j,CASE WHEN j>1 THEN v.scheduled_departure_at+((ARRAY[0,75,105,125,140])[j])*interval '1 minute' END,CASE WHEN j<5 THEN v.scheduled_departure_at+((ARRAY[0,80,110,130,140])[j])*interval '1 minute' END,j<5,j>1,CASE WHEN j<5 THEN v.online_booking_closes_at END,CASE WHEN j<5 THEN v.scheduled_departure_at+((ARRAY[0,80,110,130,140])[j]-10)*interval '1 minute' END,CASE WHEN v.status='BOARDING' AND j=1 THEN 'BOARDING' ELSE 'SCHEDULED' END FROM voyages v CROSS JOIN generate_series(1,5) j;
INSERT INTO voyage_segments(voyage_id,departure_stop_id,arrival_stop_id,segment_order,status) SELECT a.voyage_id,a.id,b.id,a.stop_order,'OPEN' FROM voyage_stops a JOIN voyage_stops b ON b.voyage_id=a.voyage_id AND b.stop_order=a.stop_order+1;
CREATE TEMP TABLE seed AS SELECT i,100000+i AS rid,100000+CASE WHEN i<=120 THEN (i-1)/10+1 ELSE 13+(i-121)%1448 END AS vid,CASE WHEN i%5=0 THEN NULL ELSE 100001+(i-1)%(SELECT count(*)::int FROM members WHERE role='USER') END AS mid,CASE WHEN i<=120 AND (i-1)/10 IN (2,3,7) AND i%10=1 THEN 6 WHEN i<=120 AND (i-1)/10 IN (2,3,7) AND i%10=2 THEN 2 WHEN i%4=0 THEN 3 ELSE 1 END AS model, (700+(i-1)/10000)::text||'테'||lpad(((i-1)%10000)::text,4,'0') AS plate FROM generate_series(1,10000) i;
ALTER TABLE seed ADD COLUMN dest integer; UPDATE seed SET dest=CASE WHEN i<=120 AND (i-1)/10=6 THEN 2+i%4 ELSE 5 END;
INSERT INTO vehicles(id,member_id,vehicle_model_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,curb_weight_kg,registration_source)
SELECT s.rid,s.mid,m.id,s.plate,m.vehicle_type,m.length_mm,m.width_mm,m.height_mm,m.curb_weight_kg,CASE WHEN s.mid IS NULL THEN 'MOCK_API' ELSE 'MANUAL' END FROM seed s JOIN vehicle_models m ON m.id=s.model;
CREATE TEMP TABLE booking_seed AS SELECT s.*,a.id AS boarding,b.id AS alighting,v.scheduled_departure_at AS dep,fp.id AS pf,fp.amount AS pa,fv.id AS vf,fv.amount AS va FROM seed s JOIN voyages v ON v.id=s.vid JOIN voyage_stops a ON a.voyage_id=v.id AND a.stop_order=1 JOIN voyage_stops b ON b.voyage_id=v.id AND b.stop_order=s.dest JOIN vehicle_models m ON m.id=s.model JOIN fares fp ON fp.departure_port_id=a.port_id AND fp.arrival_port_id=b.port_id AND fp.fare_type='PASSENGER' AND fp.category='ADULT' AND fp.status='ACTIVE' JOIN fares fv ON fv.departure_port_id=a.port_id AND fv.arrival_port_id=b.port_id AND fv.fare_type='VEHICLE' AND fv.category=m.vehicle_type AND fv.status='ACTIVE';
DO $$ BEGIN IF (SELECT count(*) FROM booking_seed)<>10000 THEN RAISE EXCEPTION 'Missing fare combinations'; END IF; END $$;
INSERT INTO reservations(id,reservation_number,member_id,booker_type,voyage_id,boarding_stop_id,alighting_stop_id,booker_name,booker_phone,booker_email,total_amount,status,confirmed_at,cancelled_at,created_at,boarding_stop_order,alighting_stop_order,fare_snapshot)
SELECT rid,'TEST-R-'||i,mid,CASE WHEN mid IS NULL THEN 'GUEST' ELSE 'MEMBER' END,vid,boarding,alighting,'테스트예약자'||i,'01000000000',coalesce(m.email,'guest-'||i||'@example.invalid'),pa*2+va,CASE WHEN i>120 AND i%10=0 THEN 'CANCELLED' ELSE 'CONFIRMED' END,dep-interval '2 days',CASE WHEN i>120 AND i%10=0 THEN dep-interval '1 day' END,dep-interval '2 days',1,dest,jsonb_build_object('vehicle',jsonb_build_object('vehicleModelId',model)) FROM booking_seed b LEFT JOIN members m ON m.id=b.mid;
INSERT INTO passengers(id,reservation_id,fare_id,name,birth_date,passenger_type,estimated_weight_kg,fare_amount,ticket_number,status,created_at)
SELECT b.rid*2+j,b.rid,b.pf,'테스트승객'||b.i||'-'||j,date '1990-01-01','ADULT',65,b.pa,'TEST-T-'||b.i||'-'||j,CASE WHEN r.status='CANCELLED' THEN 'CANCELLED' ELSE 'RESERVED' END,r.created_at FROM booking_seed b JOIN reservations r ON r.id=b.rid CROSS JOIN generate_series(0,1) j;
INSERT INTO reservation_vehicles(id,reservation_id,vehicle_id,driver_passenger_id,fare_id,plate_number,vehicle_type,length_mm,width_mm,height_mm,weight_kg,actual_weight_kg,fare_amount,status,spec_source,checked_in_at,created_at,voyage_id,member_id,booker_type,yard_state,allocated_space_pool,vehicle_model_id)
SELECT b.rid,b.rid,CASE WHEN b.mid IS NOT NULL THEN b.rid END,b.rid*2,b.vf,b.plate,m.vehicle_type,m.length_mm,m.width_mm,m.height_mm,coalesce(m.default_weight_kg,m.curb_weight_kg),CASE WHEN b.i<=120 AND NOT (b.i BETWEEN 111 AND 120 AND b.i%10=0) THEN coalesce(m.default_weight_kg,m.curb_weight_kg)+CASE WHEN b.i BETWEEN 101 AND 110 THEN 100 ELSE 0 END END,b.va,CASE WHEN r.status='CANCELLED' THEN 'CANCELLED' WHEN b.i<=120 AND NOT (b.i BETWEEN 91 AND 100 AND b.i%10=0) THEN 'CHECKED_IN' ELSE 'RESERVED' END,'MOCK_API',CASE WHEN b.i<=120 AND NOT (b.i BETWEEN 91 AND 100 AND b.i%10=0) THEN b.dep-interval '40 minutes' END,r.created_at,b.vid,b.mid,r.booker_type,CASE WHEN b.i<=120 AND NOT (b.i BETWEEN 91 AND 100 AND b.i%10=0) THEN 'WAITING' END,'GENERAL',m.id FROM booking_seed b JOIN reservations r ON r.id=b.rid JOIN vehicle_models m ON m.id=b.model;
UPDATE reservation_vehicles SET actual_weight_kg=NULL WHERE status='RESERVED';
INSERT INTO payments(id,reservation_id,order_number,payment_key,amount,status,requested_at,paid_at) SELECT id,id,'TEST-O-'||id,'TEST-P-'||id,total_amount,CASE WHEN status='CANCELLED' THEN 'REFUNDED' ELSE 'PAID' END,created_at,confirmed_at FROM reservations;
INSERT INTO refunds(payment_id,idempotency_key,cancellation_amount,refund_amount,refund_details,status,requested_at,refunded_at) SELECT p.id,'TEST-F-'||p.id,p.amount,p.amount,'{}','COMPLETED',r.cancelled_at,r.cancelled_at FROM payments p JOIN reservations r ON r.id=p.reservation_id WHERE r.status='CANCELLED';
INSERT INTO stop_assignments(member_id,voyage_stop_id,assigned_by) SELECT (SELECT min(id) FROM members WHERE role='FIELD_MANAGER'),id,(SELECT min(id) FROM members WHERE role='SUPER_ADMIN') FROM voyage_stops;
INSERT INTO plate_logs(reservation_vehicle_id,port_id,recognition_type,original_plate_number,plate_number,detection_confidence,ocr_confidence,status,recognized_at,recognition_session_id,voyage_stop_id,voyage_id,matched_at) SELECT rv.id,s.port_id,'ENTRY',rv.plate_number,rv.plate_number,.98,.97,'SUCCESS',rv.checked_in_at,'TEST-L-'||rv.id,s.id,rv.voyage_id,rv.checked_in_at FROM reservation_vehicles rv JOIN reservations r ON r.id=rv.reservation_id JOIN voyage_stops s ON s.id=r.boarding_stop_id WHERE rv.status='CHECKED_IN';
INSERT INTO vehicle_events(reservation_vehicle_id,voyage_stop_id,voyage_id,actor_id,event_type,plate_log_id,measured_weight_kg,idempotency_key,occurred_at) SELECT rv.id,l.voyage_stop_id,rv.voyage_id,(SELECT min(id) FROM members WHERE role='FIELD_MANAGER'),e.kind,CASE WHEN e.kind='CHECK_IN' THEN l.id END,CASE WHEN e.kind='WEIGH' THEN rv.actual_weight_kg END,'TEST-E-'||rv.id||'-'||e.kind,rv.checked_in_at+e.delay FROM reservation_vehicles rv JOIN plate_logs l ON l.reservation_vehicle_id=rv.id CROSS JOIN (VALUES ('CHECK_IN',interval '0 minutes'),('WEIGH',interval '1 minute'),('YARD_ENTRY',interval '2 minutes')) e(kind,delay) WHERE e.kind<>'WEIGH' OR rv.actual_weight_kg IS NOT NULL;
INSERT INTO notices(author_id,title,content,status,published_at) SELECT (SELECT min(id) FROM members WHERE role='SUPER_ADMIN'),'테스트 공지 '||i,'테스트 전용 안내','PUBLISHED',now() FROM generate_series(1,100) i;
INSERT INTO faqs(author_id,category,question,answer,display_order) SELECT (SELECT min(id) FROM members WHERE role='SUPER_ADMIN'),'GENERAL','테스트 질문 '||i,'테스트 답변',i FROM generate_series(1,50) i;
INSERT INTO resources(author_id,category,title,content,status,published_at) SELECT (SELECT min(id) FROM members WHERE role='SUPER_ADMIN'),'GENERAL','테스트 자료 '||i,'테스트 전용 자료','PUBLISHED',now() FROM generate_series(1,100) i;
INSERT INTO access_audits(actor_id,target_member_id,action,before_value,after_value) SELECT (SELECT min(id) FROM members WHERE role='SUPER_ADMIN'),id,'STATUS_CHANGED','{"status":"SUSPENDED"}','{"status":"ACTIVE"}' FROM members;
INSERT INTO guest_email_challenges(id,purpose,email,code_mac,created_at,expires_at,consumed_at) SELECT gen_random_uuid(),'CREATE','guest-'||i||'@example.invalid',md5('test-code-'||i),now()-interval '2 days',now()-interval '2 days'+interval '5 minutes',now()-interval '2 days'+interval '1 minute' FROM generate_series(1,10000) i;
INSERT INTO guest_booking_sessions(email_challenge_id,purpose,email,token_hash,created_at,expires_at,consumed_at) SELECT id,'CREATE',email,md5('test-session-'||id),consumed_at,consumed_at+interval '20 minutes',consumed_at+interval '1 minute' FROM guest_email_challenges;
DO $$ DECLARE t record; seq text; mx bigint; BEGIN FOR t IN SELECT table_name,column_name FROM information_schema.columns WHERE table_schema='public' AND is_identity='YES' LOOP seq:=pg_get_serial_sequence(format('public.%I',t.table_name),t.column_name); EXECUTE format('SELECT max(%I) FROM public.%I',t.column_name,t.table_name) INTO mx; PERFORM setval(seq,coalesce(mx,1),mx IS NOT NULL); END LOOP; END $$;
DO $$ BEGIN IF (SELECT count(*) FROM placement_plans)+(SELECT count(*) FROM placement_jobs)+(SELECT count(*) FROM vehicle_placements)+(SELECT count(*) FROM unplaced_vehicles)<>0 THEN RAISE EXCEPTION 'Unexpected placement data'; END IF; END $$;
COMMIT;
SELECT v.voyage_number,count(rv.id) AS checked_in,count(rv.actual_weight_kg) AS weighed FROM voyages v LEFT JOIN reservation_vehicles rv ON rv.voyage_id=v.id AND rv.status='CHECKED_IN' WHERE v.voyage_number LIKE 'TEST-%' GROUP BY v.voyage_number ORDER BY v.voyage_number;

-- Actual row counts for all 33 tables.
SELECT 'access_audits' AS table_name, count(*) AS row_count FROM public.access_audits
UNION ALL
SELECT 'attachments' AS table_name, count(*) AS row_count FROM public.attachments
UNION ALL
SELECT 'faqs' AS table_name, count(*) AS row_count FROM public.faqs
UNION ALL
SELECT 'fares' AS table_name, count(*) AS row_count FROM public.fares
UNION ALL
SELECT 'guest_booking_sessions' AS table_name, count(*) AS row_count FROM public.guest_booking_sessions
UNION ALL
SELECT 'guest_email_challenges' AS table_name, count(*) AS row_count FROM public.guest_email_challenges
UNION ALL
SELECT 'member_consents' AS table_name, count(*) AS row_count FROM public.member_consents
UNION ALL
SELECT 'members' AS table_name, count(*) AS row_count FROM public.members
UNION ALL
SELECT 'notices' AS table_name, count(*) AS row_count FROM public.notices
UNION ALL
SELECT 'passenger_events' AS table_name, count(*) AS row_count FROM public.passenger_events
UNION ALL
SELECT 'passengers' AS table_name, count(*) AS row_count FROM public.passengers
UNION ALL
SELECT 'payments' AS table_name, count(*) AS row_count FROM public.payments
UNION ALL
SELECT 'placement_jobs' AS table_name, count(*) AS row_count FROM public.placement_jobs
UNION ALL
SELECT 'placement_plans' AS table_name, count(*) AS row_count FROM public.placement_plans
UNION ALL
SELECT 'plate_logs' AS table_name, count(*) AS row_count FROM public.plate_logs
UNION ALL
SELECT 'ports' AS table_name, count(*) AS row_count FROM public.ports
UNION ALL
SELECT 'refresh_sessions' AS table_name, count(*) AS row_count FROM public.refresh_sessions
UNION ALL
SELECT 'refunds' AS table_name, count(*) AS row_count FROM public.refunds
UNION ALL
SELECT 'reservation_vehicles' AS table_name, count(*) AS row_count FROM public.reservation_vehicles
UNION ALL
SELECT 'reservations' AS table_name, count(*) AS row_count FROM public.reservations
UNION ALL
SELECT 'resources' AS table_name, count(*) AS row_count FROM public.resources
UNION ALL
SELECT 'stop_assignments' AS table_name, count(*) AS row_count FROM public.stop_assignments
UNION ALL
SELECT 'unplaced_vehicles' AS table_name, count(*) AS row_count FROM public.unplaced_vehicles
UNION ALL
SELECT 'vehicle_events' AS table_name, count(*) AS row_count FROM public.vehicle_events
UNION ALL
SELECT 'vehicle_models' AS table_name, count(*) AS row_count FROM public.vehicle_models
UNION ALL
SELECT 'vehicle_placements' AS table_name, count(*) AS row_count FROM public.vehicle_placements
UNION ALL
SELECT 'vehicles' AS table_name, count(*) AS row_count FROM public.vehicles
UNION ALL
SELECT 'vessel_assignments' AS table_name, count(*) AS row_count FROM public.vessel_assignments
UNION ALL
SELECT 'vessel_decks' AS table_name, count(*) AS row_count FROM public.vessel_decks
UNION ALL
SELECT 'vessels' AS table_name, count(*) AS row_count FROM public.vessels
UNION ALL
SELECT 'voyage_segments' AS table_name, count(*) AS row_count FROM public.voyage_segments
UNION ALL
SELECT 'voyage_stops' AS table_name, count(*) AS row_count FROM public.voyage_stops
UNION ALL
SELECT 'voyages' AS table_name, count(*) AS row_count FROM public.voyages
ORDER BY table_name;
