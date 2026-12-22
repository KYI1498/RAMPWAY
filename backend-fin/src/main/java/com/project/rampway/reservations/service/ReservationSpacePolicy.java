package com.project.rampway.reservations.service;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.dto.VoyageDtos;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

// 확정된 항차 정책과 현재 점유량에서 고객이 사용할 수 있는 공간 유형을 산정한다.
@Service
public class ReservationSpacePolicy {
    private static final String GENERAL = "GENERAL";
    private static final String RESIDENT = "ISLAND_RESIDENT";
    private static final String WHITELIST = "WHITELIST";

    private final JdbcTemplate jdbc;
    private final JwtTokens tokens;
    private final ObjectMapper json;
    private final ReservationLoadProperties loads;

    public ReservationSpacePolicy(JdbcTemplate jdbc, JwtTokens tokens, ObjectMapper json, ReservationLoadProperties loads) {
        this.jdbc = jdbc;
        this.tokens = tokens;
        this.json = json;
        this.loads = loads;
    }

    // 배치 검증이나 왕복 견적 처리 중 마감 시각을 넘겼는지 저장 직전에 다시 확인한다.
    public void requireOnlineOpen(Long voyageId) {
        Boolean closed = jdbc.queryForObject("""
            select clock_timestamp() >= coalesce(online_booking_closes_at,
                date_trunc('day', scheduled_departure_at at time zone 'Asia/Seoul') at time zone 'Asia/Seoul')
            from voyages where id = ?
            """, Boolean.class, voyageId);
        if (Boolean.TRUE.equals(closed)) {
            throw new ApiException(ErrorCode.RESERVATION_CAPACITY_CHANGED);
        }
    }

    // 조회와 최종 저장에서 동일한 입력으로 배치 판정 범위를 구성한다.
    public Context inspect(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request, VoyageDtos.Availability availability) {
        return inspect(actor, request, availability, null, false);
    }

    // 일정 변경은 이미 인증한 비회원 MANAGE 세션도 기관 차량 자격을 확인할 수 있다.
    public Context inspectForSchedule(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request,
                                      VoyageDtos.Availability availability) {
        return inspect(actor, request, availability, null, true);
    }

    // 허가된 기존 차량만 공용·보호 공간과 차량 그룹 집계에서 제외한다.
    public Context inspect(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request,
                           VoyageDtos.Availability availability, Long replacedVehicleId) {
        return inspect(actor, request, availability, replacedVehicleId, replacedVehicleId != null);
    }

    private Context inspect(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request,
                            VoyageDtos.Availability availability, Long replacedVehicleId, boolean management) {
        if (request.vehicleModelId() == null || !availability.available()) return null;
        // 공통 DB가 잡고 있는 교체 공간은 새 차량으로 다시 사용할 수 없다.
        Boolean held = jdbc.queryForObject("""
            select booking_vehicle_change_in_progress(?, b.stop_order, a.stop_order)
            from voyage_stops b join voyage_stops a on a.voyage_id = b.voyage_id
            where b.voyage_id = ? and b.id = ? and a.id = ?
            """, Boolean.class, request.voyageId(), request.voyageId(), request.boardingStopId(), request.alightingStopId());
        if (Boolean.TRUE.equals(held)) {
            return new Context(List.of(), List.of(), null, null, null, "VEHICLE_CHANGE_SPACE_HELD", null);
        }

        var rows = jdbc.query("""
            select v.vehicle_space_policy_snapshot::text as policy, m.length_mm, m.width_mm, m.max_weight_kg,
                   b.port_id as boarding_port, a.port_id as alighting_port, v.operation_date,
                   booking_vehicle_group(m.vehicle_type, m.max_weight_kg, m.model_name) as vehicle_group
            from voyages v join voyage_stops b on b.id = ? and b.voyage_id = v.id
            join voyage_stops a on a.id = ? and a.voyage_id = v.id
            join vehicle_models m on m.id = ? where v.id = ?
            """, (rs, row) -> new Policy(rs.getString("policy"),
                (long) rs.getInt("length_mm") * rs.getInt("width_mm"), rs.getBigDecimal("max_weight_kg"),
                rs.getLong("boarding_port"), rs.getLong("alighting_port"), rs.getString("vehicle_group"),
                rs.getObject("operation_date", java.time.LocalDate.class)),
                request.boardingStopId(), request.alightingStopId(), request.vehicleModelId(), request.voyageId());
        if (rows.isEmpty()) throw unavailable();
        var policy = rows.getFirst();
        Instant now = Instant.now();
        // 보호구역 정책과 별개로 모든 항차에서 구간별 차량 그룹 한도를 검사한다.
        var occupancy = availability.segments().stream().map(segment -> occupied(segment.segmentId(), now))
                .map(value -> replacedVehicleId == null ? value : new Occupied(value.revision(), value.whitelistReleasedAt(),
                    value.residentReleasedAt(), value.vehicles().stream().filter(vehicle -> vehicle.id() != replacedVehicleId).toList()))
                .toList();
        if (!"GENERAL".equals(policy.group())) {
            for (int i = 0; i < occupancy.size(); i++) {
                if (groupLimitReached(policy.group(), occupancy.get(i))) {
                    return new Context(List.of(), List.of(), null, null, null,
                            "VEHICLE_GROUP_SEGMENT_LIMIT", availability.segments().get(i).segmentId());
                }
            }
        }
        if (policy.snapshot() == null) return null;
        var configuration = json.readTree(policy.snapshot());
        long area = 0;
        for (var deck : configuration.path("decks")) {
            long deckArea = deck.path("usableVehicleAreaMm2").asLong();
            if (deckArea <= 0) throw unavailable();
            area = Math.addExact(area, deckArea);
        }
        if (area == 0 || policy.area() <= 0 || policy.weight() == null) throw unavailable();

        var whitelist = whitelist(actor, request, policy.operationDate(), management);
        var resident = resident(actor, policy);
        var candidates = new ArrayList<>(orderedPools(whitelist != null, resident != null));
        var revisions = new ArrayList<SegmentRevision>();
        var inputs = new ArrayList<String>();
        for (int i = 0; i < occupancy.size(); i++) {
            var segment = availability.segments().get(i);
            var occupied = occupancy.get(i);
            if (occupied.vehicles().stream().anyMatch(vehicle -> vehicle.pool() == null)) throw unavailable();
            revisions.add(new SegmentRevision(segment.segmentId(), occupied.revision()));
            inputs.add(occupied.toString());
            final long usableArea = area;
            candidates.removeIf(pool -> !fits(pool, configuration, usableArea, policy,
                    request.passengers(), segment, occupied, now));
        }
        // 판정은 구간 버전뿐 아니라 대기 예약 만료로 바뀐 실제 점유 목록에도 묶는다.
        String fingerprint = tokens.digest("booking-space-v5", request.voyageId() + "|" + request.boardingStopId()
                + "|" + request.alightingStopId() + "|" + request.passengers() + "|" + request.vehicleModelId()
                + "|" + (replacedVehicleId == null ? "" : replacedVehicleId)
                + "|" + policy.snapshot() + "|"
                + policy.weight() + "|" + (whitelist == null ? "" : whitelist.vehicleId()) + "|" + candidates + "|" + revisions + "|" + inputs);
        return new Context(List.copyOf(candidates), List.copyOf(revisions), fingerprint, resident, whitelist, null, null);
    }

    // 자격이 두 개면 화이트리스트 구역을 먼저 시도하고 공용 구역은 마지막에 시도한다.
    /**
     * Returns the current logical whitelist allocation for the outbound segment of a stop.
     * All amounts use the same voyage snapshot, reservation rows and release timestamp as
     * {@link #fits(String, tools.jackson.databind.JsonNode, long, Policy, int, VoyageDtos.SegmentCapacity, Occupied, Instant)}.
     */
    public WhitelistSpaceStatus whitelistSpaceStatus(long voyageId, long stopId) {
        var rows = jdbc.query("""
            select v.vehicle_space_policy_snapshot::text as policy, p.name as port_name,
                   s.id as segment_id
            from voyage_stops vs
            join voyages v on v.id = vs.voyage_id
            join ports p on p.id = vs.port_id
            left join voyage_segments s on s.voyage_id = vs.voyage_id and s.departure_stop_id = vs.id
            where vs.voyage_id = ? and vs.id = ?
            """, (rs, row) -> new WhitelistSegmentMeta(rs.getString("policy"), rs.getString("port_name"),
                (Long) rs.getObject("segment_id")), voyageId, stopId);
        if (rows.isEmpty()) throw unavailable();
        var meta = rows.getFirst();
        if (meta.policy() == null) throw unavailable();

        long usableArea = usableVehicleArea(meta.policy());
        long quota = usableArea / 10;
        if (meta.segmentId() == null) {
            return new WhitelistSpaceStatus(voyageId, stopId, meta.portName(), null, usableArea,
                    quota, 0, 0, 0, percent(quota, usableArea), BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, false, null, false);
        }

        var occupied = occupied(meta.segmentId(), Instant.now());
        long used = area(occupied, WHITELIST);
        long unused = Math.max(0, quota - used);
        boolean released = released(occupied.whitelistReleasedAt(), Instant.now());
        long protectedRemaining = released ? 0 : unused;
        long releasedUnused = released ? unused : 0;
        return new WhitelistSpaceStatus(voyageId, stopId, meta.portName(), meta.segmentId(), usableArea,
                quota, used, protectedRemaining, releasedUnused, percent(quota, usableArea),
                percent(used, quota), percent(protectedRemaining, quota), percent(releasedUnused, quota), released,
                occupied.whitelistReleasedAt(), true);
    }

    private long usableVehicleArea(String policySnapshot) {
        var configuration = json.readTree(policySnapshot);
        long area = 0;
        for (var deck : configuration.path("decks")) {
            long deckArea = deck.path("usableVehicleAreaMm2").asLong();
            if (deckArea <= 0) throw unavailable();
            area = Math.addExact(area, deckArea);
        }
        if (area <= 0) throw unavailable();
        return area;
    }

    private BigDecimal percent(long amount, long total) {
        if (amount <= 0 || total <= 0) return BigDecimal.ZERO.setScale(2);
        return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private record WhitelistSegmentMeta(String policy, String portName, Long segmentId) {}

    public record WhitelistSpaceStatus(long voyageId, long stopId, String portName, Long segmentId,
                                       long totalUsableAreaMm2, long allocatedAreaMm2, long usedAreaMm2,
                                       long protectedRemainingAreaMm2, long releasedUnusedAreaMm2,
                                       BigDecimal allocatedRatioPercent, BigDecimal usedOfAllocationPercent,
                                       BigDecimal protectedRemainingPercent, BigDecimal releasedUnusedPercent,
                                       boolean released, Instant releasedAt, boolean hasOutboundSegment) {}

    static List<String> orderedPools(boolean whitelist, boolean resident) {
        var pools = new ArrayList<String>();
        if (whitelist) pools.add(WHITELIST);
        if (resident) pools.add(RESIDENT);
        pools.add(GENERAL);
        return List.copyOf(pools);
    }

    // 회원 소유 차량은 본인 등록번호를 사용한다. 기관 등록 차량은 등록된 번호판으로 확인한다.
    private Whitelist whitelist(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request, java.time.LocalDate date, boolean replacing) {
        if (actor == null || !(actor.role() == Role.USER
                || (actor.role() == Role.GUEST && (replacing ? "MANAGE" : "CREATE").equals(actor.guestPurpose())))) return null;
        String plate = request.plateNumber() == null ? null
                : com.project.rampway.vehicles.service.VehicleService.normalizePlate(request.plateNumber());
        Long memberId = actor.role() == Role.USER ? actor.memberId() : null;
        if (request.savedVehicleId() != null) {
            var saved = jdbc.queryForList("""
                select plate_number from vehicles where id = ? and member_id = ? and deleted_at is null
                    and vehicle_model_id = ?
                """, String.class, request.savedVehicleId(), memberId, request.vehicleModelId());
            if (saved.isEmpty() || (plate != null && !plate.equals(saved.getFirst()))) {
                throw new ApiException(ErrorCode.INVALID_INPUT, "등록 차량 정보를 확인해 주세요.");
            }
            plate = saved.getFirst();
        }
        if (plate == null) return null;
        return jdbc.query("""
            select w.id from vehicles w join vehicle_models m on m.id = ?
            where upper(w.plate_number) = ? and w.whitelist_enabled and w.deleted_at is null
              and w.whitelist_valid_until >= ? and (w.member_id is null or w.member_id = ?)
              and (w.vehicle_model_id = m.id or (w.vehicle_model_id is null
                and w.vehicle_type = m.vehicle_type and w.length_mm = m.length_mm
                and w.width_mm = m.width_mm and w.height_mm = m.height_mm))
            """, (rs, row) -> new Whitelist(rs.getLong(1)), request.vehicleModelId(), plate, date, memberId)
                .stream().findFirst().orElse(null);
    }

    // 운영자가 확인한 항구와 유효기간만 인정한다. 고객이 입력한 자격 값은 읽지 않는다.
    private Resident resident(SessionPrincipal actor, Policy policy) {
        if (actor == null || actor.role() != Role.USER) return null;
        return jdbc.query("""
            select (proof->>'verifiedAt')::timestamptz, (proof->>'verifiedBy')::bigint
            from (select island_resident_verification as proof from members
                  where id = ? and status = 'ACTIVE' and deleted_at is null) m
            where (proof->>'portId')::bigint in (?, ?)
              and (proof->>'validUntil')::date >= (now() at time zone 'Asia/Seoul')::date
              and (proof->>'verifiedAt')::timestamptz <= now()
              and exists (select 1 from members admin where admin.id = (proof->>'verifiedBy')::bigint
                  and admin.role in ('ADMIN','SUPER_ADMIN','FIELD_MANAGER'))
            """, (rs, row) -> new Resident(rs.getTimestamp(1).toInstant(), rs.getLong(2)),
                actor.memberId(), policy.boardingPort(), policy.alightingPort()).stream().findFirst().orElse(null);
    }

    // 공용 접수는 보호구역의 미사용 면적과 별도로 설정한 보호 중량을 남겨야 한다.
    boolean fits(String pool, tools.jackson.databind.JsonNode configuration, long usableArea, Policy policy,
                         int passengers, VoyageDtos.SegmentCapacity segment, Occupied occupied, Instant now) {
        boolean whitelistReleased = released(occupied.whitelistReleasedAt(), now);
        boolean residentReleased = released(occupied.residentReleasedAt(), now);
        long remainingArea = budget(pool, usableArea, area(occupied, WHITELIST), area(occupied, RESIDENT),
                area(occupied, GENERAL), whitelistReleased, residentReleased).remaining();
        // 선택한 구역은 자기 보호 중량을 쓰고, 다른 유형에 남겨둔 중량은 건드리지 않는다.
        BigDecimal protectedWeight = WHITELIST.equals(pool) ? BigDecimal.ZERO
                : unusedWeight(configuration.path("whitelistReservedWeightKg"), occupied, WHITELIST, whitelistReleased);
        if (!RESIDENT.equals(pool)) {
            protectedWeight = protectedWeight.add(unusedWeight(configuration.path("islandResidentReservedWeightKg"),
                    occupied, RESIDENT, residentReleased));
        }
        BigDecimal passengerWeight = loads.passengerWeightKg().multiply(BigDecimal.valueOf(passengers));
        // 여객 중량은 전체 적재 한도에만 차감하고 보호 중량은 차량 예산에 남긴다.
        BigDecimal availableWeight = segment.remainingCombinedVehicleWeightKg()
                .min(segment.remainingTotalLoadKg().subtract(passengerWeight));
        return policy.area() <= remainingArea
                && availableWeight.subtract(policy.weight()).compareTo(protectedWeight) >= 0;
    }

    // 예약 판정과 현황 조회가 같은 면적 예산을 사용한다.
    record AreaBudget(long base, long used, long releasedToGeneral, long transferredIn, long effective, long remaining) {}

    static AreaBudget budget(String pool, long usable, long whitelistUsed, long residentUsed, long generalUsed,
                             boolean whitelistReleased, boolean residentReleased) {
        long whitelist = usable / 10;
        long resident = usable / 5;
        long whiteTransfer = whitelistReleased ? Math.max(0, whitelist - whitelistUsed) : 0;
        long residentTransfer = residentReleased ? Math.max(0, resident - residentUsed) : 0;
        return switch (pool) {
            case WHITELIST -> new AreaBudget(whitelist, whitelistUsed, whiteTransfer, 0,
                    whitelist - whiteTransfer, whitelistReleased ? 0 : whitelist - whitelistUsed);
            case RESIDENT -> new AreaBudget(resident, residentUsed, residentTransfer, 0,
                    resident - residentTransfer, residentReleased ? 0 : resident - residentUsed);
            default -> {
                long base = usable - whitelist - resident;
                long incoming = whiteTransfer + residentTransfer;
                yield new AreaBudget(base, generalUsed, 0, incoming, base + incoming, base + incoming - generalUsed);
            }
        };
    }

    public record PoolSummary(String pool, int policyPercent, long reservedAreaMm2, long usedAreaMm2,
                              long loadedCount, long reservedCount, long releasedToGeneralAreaMm2,
                              long transferredInAreaMm2, long effectiveAreaMm2, long remainingAreaMm2,
                              BigDecimal usedPercent) {}
    public record AreaSummary(long segmentId, long usableAreaMm2, long whitelistAreaMm2,
                              long whitelistUsedMm2, long protectedAreaMm2, boolean released,
                              List<PoolSummary> pools) {}

    // 출항 구간의 예약 정책과 유효 점유를 동일한 기준으로 집계한다.
    public AreaSummary areaSummary(long stopId) {
        record Row(long segment, String snapshot) {}
        var rows = jdbc.query("""
            select s.id, v.vehicle_space_policy_snapshot::text
            from voyage_stops b join voyage_segments s
              on s.voyage_id = b.voyage_id and s.departure_stop_id = b.id
            join voyages v on v.id = b.voyage_id where b.id = ?
            """, (rs, n) -> new Row(rs.getLong(1), rs.getString(2)), stopId);
        if (rows.isEmpty() || rows.getFirst().snapshot() == null) return null;
        var row = rows.getFirst();
        long area = 0;
        for (var deck : json.readTree(row.snapshot()).path("decks")) {
            long value = deck.path("usableVehicleAreaMm2").asLong();
            if (value <= 0) throw unavailable();
            area = Math.addExact(area, value);
        }
        if (area <= 0) return null;
        var now = Instant.now();
        var occupied = occupied(row.segment(), now);
        long reserved = area / 10;
        long used = area(occupied, WHITELIST);
        boolean released = released(occupied.whitelistReleasedAt(), now);
        boolean residentReleased = released(occupied.residentReleasedAt(), now);
        long residentUsed = area(occupied, RESIDENT);
        long generalUsed = area(occupied, GENERAL);
        var pools = new ArrayList<PoolSummary>();
        for (String pool : List.of(GENERAL, RESIDENT, WHITELIST)) {
            int percent = WHITELIST.equals(pool) ? 10 : RESIDENT.equals(pool) ? 20 : 70;
            var budget = budget(pool, area, used, residentUsed, generalUsed, released, residentReleased);
            long loaded = occupied.vehicles().stream().filter(v -> pool.equals(v.pool()) && "LOADED".equals(v.status())).count();
            long count = occupied.vehicles().stream().filter(v -> pool.equals(v.pool())).count();
            pools.add(new PoolSummary(pool, percent, budget.base(), budget.used(), loaded, count,
                    budget.releasedToGeneral(), budget.transferredIn(), budget.effective(),
                    Math.max(0, budget.remaining()), percent(budget.used(), budget.effective())));
        }
        return new AreaSummary(row.segment(), area, reserved, used,
                released ? 0 : Math.max(0, reserved - used), released, List.copyOf(pools));
    }

    private boolean released(Instant release, Instant now) {
        return release != null && !release.isAfter(now);
    }

    private long area(Occupied occupied, String pool) {
        return occupied.vehicles().stream().filter(vehicle -> pool.equals(vehicle.pool()))
                .mapToLong(VehicleInput::area).sum();
    }

    private BigDecimal unusedWeight(tools.jackson.databind.JsonNode configured, Occupied occupied, String pool, boolean released) {
        if (released || !configured.isNumber()) return BigDecimal.ZERO;
        var used = occupied.vehicles().stream().filter(vehicle -> pool.equals(vehicle.pool()))
                .map(VehicleInput::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        return configured.decimalValue().subtract(used).max(BigDecimal.ZERO);
    }

    // 사전 조회와 저장 트리거가 동일한 V6.1 한도 함수를 호출한다.
    private boolean groupLimitReached(String candidate, Occupied occupied) {
        var counts = occupied.vehicles().stream().collect(java.util.stream.Collectors.groupingBy(
                VehicleInput::group, java.util.stream.Collectors.counting()));
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select booking_vehicle_group_limit_reached(?, ?, ?, ?, ?)", Boolean.class, candidate,
                counts.getOrDefault("MEDIUM", 0L), counts.getOrDefault("LARGE", 0L),
                counts.getOrDefault("MIXER", 0L), counts.getOrDefault("TANKER", 0L)));
    }

    // 각 구간의 실제 유효 차량만 읽는다. 번호판·예약자·이메일은 배치 입력에 넣지 않는다.
    private Occupied occupied(Long segmentId, Instant now) {
        var rows = jdbc.query("""
            select s.placement_input_revision, s.whitelist_released_at, s.island_resident_released_at,
                   rv.id, rv.allocated_space_pool, rv.length_mm, rv.width_mm, rv.height_mm,
                   coalesce(rv.actual_weight_kg, rv.weight_kg) as weight, rv.actual_position::text as position,
                   rv.status, rv.vehicle_group
            from voyage_segments s
            left join lateral (
              select rv.*, booking_vehicle_group(rv.vehicle_type, coalesce(vm.max_weight_kg,rv.weight_kg),vm.model_name) as vehicle_group
              from reservations r join reservation_vehicles rv on rv.reservation_id = r.id
              left join vehicles registered on registered.id = coalesce(rv.whitelist_vehicle_id,rv.vehicle_id)
              left join vehicle_models vm on vm.id = coalesce(case when jsonb_typeof(r.fare_snapshot->'vehicle'->'vehicleModelId') = 'number'
                  then (r.fare_snapshot->'vehicle'->>'vehicleModelId')::bigint end, registered.vehicle_model_id)
              where r.voyage_id = s.voyage_id and r.boarding_stop_order <= s.segment_order
                and s.segment_order < r.alighting_stop_order
                and rv.status not in ('CANCELLED','NO_SHOW','UNLOADED')
                and (r.status in ('CONFIRMED','PARTIALLY_CANCELLED')
                  or (r.status = 'PENDING' and (r.expires_at > ? or exists (
                    select 1 from payments p where p.reservation_id = coalesce(r.round_trip_root_id,r.id)
                    and p.status = 'PENDING' and p.payment_key is not null))))
            ) rv on true where s.id = ? order by rv.id
            """, (rs, row) -> new OccupiedRow(rs.getLong(1), instant(rs.getTimestamp(2)), instant(rs.getTimestamp(3)),
                rs.getObject("id") == null ? null : new VehicleInput(rs.getLong("id"), rs.getString("allocated_space_pool"),
                rs.getInt("length_mm"), rs.getInt("width_mm"), rs.getInt("height_mm"), rs.getBigDecimal("weight"),
                rs.getString("position"), rs.getString("status"), rs.getString("vehicle_group"))), Timestamp.from(now), segmentId);
        if (rows.isEmpty()) throw unavailable();
        var first = rows.getFirst();
        return new Occupied(first.revision(), first.whitelistReleasedAt(), first.residentReleasedAt(),
                rows.stream().map(OccupiedRow::vehicle).filter(java.util.Objects::nonNull).toList());
    }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
    }

    record Policy(String snapshot, long area, BigDecimal weight, long boardingPort, long alightingPort, String group, java.time.LocalDate operationDate) {}
    record VehicleInput(long id, String pool, int length, int width, int height, BigDecimal weight,
                                String position, String status, String group) {
        long area() { return (long) length * width; }
    }
    private record OccupiedRow(long revision, Instant whitelistReleasedAt, Instant residentReleasedAt, VehicleInput vehicle) {}
    record Occupied(long revision, Instant whitelistReleasedAt, Instant residentReleasedAt, List<VehicleInput> vehicles) {}
    public record Resident(Instant verifiedAt, Long verifiedBy) {}
    public record SegmentRevision(Long segmentId, long revision) {}
    public record Whitelist(Long vehicleId) {}
    public record Context(List<String> allowedSpacePools, List<SegmentRevision> segmentRevisions,
                          String inputFingerprint, Resident resident, Whitelist whitelist,
                          String failureReason, Long failedSegmentId) {
        public Context(List<String> allowedSpacePools, List<SegmentRevision> segmentRevisions, String inputFingerprint,
                       Resident resident) {
            this(allowedSpacePools, segmentRevisions, inputFingerprint, resident, null, null, null);
        }
    }
}
