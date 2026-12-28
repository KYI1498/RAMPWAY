package com.project.rampway.reservations.service;

import com.project.rampway.placement.admin.dto.PlacementDtos.AreaSummary;

import com.project.rampway.placement.admin.dto.PlacementDtos.PoolSummary;

import com.project.rampway.placement.admin.dto.PlacementDtos.WhitelistSpaceStatus;

import com.project.rampway.reservations.dto.ReservationDtos.SegmentRevision;

import com.project.rampway.common.exception.ApiException;
import com.project.rampway.common.exception.ErrorCode;
import com.project.rampway.security.JwtTokens;
import com.project.rampway.security.Role;
import com.project.rampway.security.SessionPrincipal;
import com.project.rampway.voyages.dto.VoyageDtos;
import com.project.rampway.voyages.service.CustomerVoyageVisibility;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.ObjectMapper;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.vehicles.repository.VehicleRepository;
import com.project.rampway.members.repository.MemberRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import org.springframework.stereotype.Service;

// 확정된 항차 정책과 현재 점유량에서 고객이 사용할 수 있는 공간 유형을 산정한다.
@Service
public class ReservationSpacePolicy {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ReservationSpacePolicy.class);
    private static final String GENERAL = "GENERAL";
    private static final String RESIDENT = "ISLAND_RESIDENT";
    private static final String WHITELIST = "WHITELIST";

    private final VoyageRepository voyages;
    private final VoyageSegmentRepository segments;
    private final VehicleModelRepository models;
    private final VehicleRepository registeredVehicles;
    private final MemberRepository members;
    private final ReservationRepository reservations;
    private final JwtTokens tokens;
    private final ObjectMapper json;
    private final ReservationLoadProperties loads;
    private final CustomerVoyageVisibility visibility;

    public ReservationSpacePolicy(VoyageRepository voyages, VoyageSegmentRepository segments,
            VehicleModelRepository models, VehicleRepository registeredVehicles, MemberRepository members,
            ReservationRepository reservations, JwtTokens tokens, ObjectMapper json, ReservationLoadProperties loads,
            CustomerVoyageVisibility visibility) {
        this.voyages = voyages;
        this.segments = segments;
        this.models = models;
        this.registeredVehicles = registeredVehicles;
        this.members = members;
        this.reservations = reservations;
        this.tokens = tokens;
        this.json = json;
        this.loads = loads;
        this.visibility = visibility;
    }

    // 배치 검증이나 왕복 견적 처리 중 마감 시각을 넘겼는지 저장 직전에 다시 확인한다.
    public void requireOnlineOpen(Long voyageId) {
        Boolean closed = voyages.isOnlineBookingClosed(voyageId);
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
        return inspectBatch(actor, request, availability, replacedVehicleId, management, List.of());
    }

    // 동일 요청의 앞선 차량을 임시 점유로 더한다. 각 차량을 빈 공간에서 따로 검사하면 다중 접수가 초과될 수 있다.
    public Context inspectBatch(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request,
            VoyageDtos.Availability availability, List<VehicleInput> pending) {
        return inspectBatch(actor, request, availability, null, actor != null && "MANAGE".equals(actor.guestPurpose()), pending);
    }

    private Context inspectBatch(SessionPrincipal actor, VoyageDtos.AvailabilityRequest request,
            VoyageDtos.Availability availability, Long replacedVehicleId, boolean management, List<VehicleInput> pending) {
        if (request.vehicleModelId() == null || !availability.available()) return null;
        // 공통 DB가 잡고 있는 교체 공간은 새 차량으로 다시 사용할 수 없다.
        Boolean held = reservations.hasVehicleChangeHold(request.voyageId(), request.boardingStopId(), request.alightingStopId());
        if (Boolean.TRUE.equals(held)) {
            return new Context(List.of(), List.of(), null, null, null, "VEHICLE_CHANGE_SPACE_HELD", null);
        }

        var stored = voyages.findBookingSpacePolicy(request.voyageId(), request.boardingStopId(), request.alightingStopId(), request.vehicleModelId())
                .orElseThrow(this::unavailable);
        var policy = new Policy(stored.getSnapshot(), stored.getArea(), stored.getWeight(), stored.getBoardingPort(),
                stored.getAlightingPort(), stored.getGroupCode(), stored.getOperationDate());
        Instant now = Instant.now();
        // 보호구역 정책과 별개로 모든 항차에서 구간별 차량 그룹 한도를 검사한다.
        var occupancy = availability.segments().stream().map(segment -> occupied(segment.segmentId(), now))
                .map(value -> replacedVehicleId == null ? value : new Occupied(value.revision(), value.whitelistReleasedAt(),
                    value.residentReleasedAt(), value.vehicles().stream().filter(vehicle -> vehicle.id() != replacedVehicleId).toList()))
                .toList();
        occupancy = occupancy.stream().map(value -> {
            var all = new ArrayList<>(value.vehicles());
            all.addAll(pending);
            return new Occupied(value.revision(), value.whitelistReleasedAt(), value.residentReleasedAt(), List.copyOf(all));
        }).toList();
        if (!"GENERAL".equals(policy.group())) {
            for (int i = 0; i < occupancy.size(); i++) {
                if (groupLimitReached(policy.group(), occupancy.get(i))) {
                    return new Context(List.of(), List.of(), null, null, null,
                            "VEHICLE_GROUP_SEGMENT_LIMIT", availability.segments().get(i).segmentId());
                }
            }
        }
        // 항차 생성 시 확정된 정책 스냅샷을 사용한다. 호출자는 스냅샷 없는 차량 판정을 성공으로 간주하면 안 된다.
        // 차량 예약은 항차 공간 정책이 없으면 보호 구역 검사를 건너뛸 수 없다.
        if (policy.snapshot() == null) throw unavailable();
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
            BigDecimal pendingWeight = pending.stream().map(VehicleInput::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
            segment = new VoyageDtos.SegmentCapacity(segment.segmentId(), segment.status(), segment.remainingPassengers(),
                    segment.remainingVehicles() - pending.size(), segment.remainingVehicleWeightKg().subtract(pendingWeight),
                    segment.remainingCombinedVehicleWeightKg().subtract(pendingWeight), segment.remainingTotalLoadKg().subtract(pendingWeight));
            final var capacitySegment = segment;
            var occupied = occupancy.get(i);
            // 누락된 차량 ID만 제한적으로 기록해 운영자가 구역 배정 데이터를 찾을 수 있게 한다.
            var missing = occupied.vehicles().stream().filter(vehicle -> vehicle.pool() == null).toList();
            if (!missing.isEmpty()) {
                log.warn("예약 공간 구역 누락: voyageId={}, segmentId={}, nullPoolCount={}, reservationVehicleIds={}",
                        request.voyageId(), segment.segmentId(), missing.size(),
                        missing.stream().map(VehicleInput::id).sorted().limit(5).toList());
                throw unavailable();
            }
            revisions.add(new SegmentRevision(segment.segmentId(), occupied.revision()));
            inputs.add(occupied.toString());
            final long usableArea = area;
            candidates.removeIf(pool -> !fits(pool, configuration, usableArea, policy,
                    request.passengers(), capacitySegment, occupied, now));
        }
        // 구간 버전과 실제 점유 목록을 함께 포함해 대기 예약 만료로 공간이 바뀐 경우도 구분한다.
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
        var stored = segments.findWhitelistSegmentPolicy(voyageId, stopId).orElseThrow(this::unavailable);
        var meta = new WhitelistSegmentMeta(stored.getPolicy(), stored.getPortName(), stored.getSegmentId());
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
            var saved = registeredVehicles.findByIdAndMemberIdAndDeletedAtIsNull(request.savedVehicleId(), memberId)
                    .filter(vehicle -> java.util.Objects.equals(vehicle.getVehicleModelId(), request.vehicleModelId()));
            if (saved.isEmpty() || (plate != null && !plate.equals(saved.get().getPlateNumber()))) {
                throw new ApiException(ErrorCode.INVALID_INPUT, "등록 차량 정보를 확인해 주세요.");
            }
            plate = saved.get().getPlateNumber();
        }
        if (plate == null) return null;
        // 시연 기관 차량은 demo 프로파일의 지정 항차에서만 보호 공간 자격을 얻는다.
        return registeredVehicles.findQualifiedWhitelistIds(request.vehicleModelId(), plate, date, memberId,
                visibility.allowEstrDemo(), request.voyageId()).stream()
                .findFirst().map(Whitelist::new).orElse(null);
    }

    // 운영자가 확인한 항구와 유효기간만 인정한다. 고객이 입력한 자격 값은 읽지 않는다.
    private Resident resident(SessionPrincipal actor, Policy policy) {
        if (actor == null || actor.role() != Role.USER) return null;
        return members.findBookingResident(actor.memberId(), policy.boardingPort(), policy.alightingPort()).stream()
                .findFirst().map(value -> new Resident(value.getVerifiedAt(), value.getVerifiedBy())).orElse(null);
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

    // 출항 구간의 예약 정책과 유효 점유를 동일한 기준으로 집계한다.
    public AreaSummary areaSummary(long stopId) {
        var stored = segments.findOutboundSpacePolicy(stopId);
        if (stored.isEmpty() || stored.get().getSnapshot() == null) return null;
        var row = stored.get();
        long area = 0;
        for (var deck : json.readTree(row.getSnapshot()).path("decks")) {
            long value = deck.path("usableVehicleAreaMm2").asLong();
            if (value <= 0) throw unavailable();
            area = Math.addExact(area, value);
        }
        if (area <= 0) return null;
        var now = Instant.now();
        var occupied = occupied(row.getSegmentId(), now);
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
        return new AreaSummary(row.getSegmentId(), area, reserved, used,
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
        return models.bookingGroupLimitReached(candidate, counts.getOrDefault("MEDIUM", 0L), counts.getOrDefault("LARGE", 0L),
                counts.getOrDefault("MIXER", 0L), counts.getOrDefault("TANKER", 0L));
    }

    // 각 구간의 실제 유효 차량만 읽는다. 번호판·예약자·이메일은 배치 입력에 넣지 않는다.
    // DB 조회는 레포지토리에서 수행하고 여기서는 정책 계산에 필요한 내부 상태로만 변환한다.
    // 차량이 없는 구간도 구간 버전·보호 공간 해제 시각은 필요하므로 조회 결과의 빈 차량 행을 보존해 읽는다.
    private Occupied occupied(Long segmentId, Instant now) {
        var rows = segments.findBookingOccupancy(segmentId, now);
        if (rows.isEmpty()) throw unavailable();
        var first = rows.getFirst();
        var vehicles = rows.stream().filter(row -> row.getVehicleId() != null).map(row -> new VehicleInput(
                row.getVehicleId(), row.getPool(), row.getLength(), row.getWidth(), row.getHeight(), row.getWeight(),
                row.getPosition(), row.getStatus(), row.getGroupCode())).toList();
        return new Occupied(first.getRevision(), first.getWhitelistReleasedAt(), first.getResidentReleasedAt(), vehicles);
    }

    private ApiException unavailable() {
        return new ApiException(ErrorCode.CAPACITY_POLICY_UNAVAILABLE);
    }

    record Policy(String snapshot, long area, BigDecimal weight, long boardingPort, long alightingPort, String group, java.time.LocalDate operationDate) {}
    public record VehicleInput(long id, String pool, int length, int width, int height, BigDecimal weight,
                                String position, String status, String group) {
        long area() { return (long) length * width; }
    }
    record Occupied(long revision, Instant whitelistReleasedAt, Instant residentReleasedAt, List<VehicleInput> vehicles) {}
    public record Resident(Instant verifiedAt, Long verifiedBy) {}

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
