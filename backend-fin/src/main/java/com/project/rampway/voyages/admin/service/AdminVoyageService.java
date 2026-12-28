package com.project.rampway.voyages.admin.service;

import com.project.rampway.common.dto.AdminPage;
import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.common.json.JpaJson;
import com.project.rampway.voyages.admin.dto.VoyageDto;
import com.project.rampway.voyages.entity.Voyage;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.vessels.repository.VesselDeckRepository;

import org.springframework.data.domain.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.databind.JsonNode;

import java.util.Set;

// 운항 일정과 선박을 등록·변경하며 수정 가능한 운항 상태인지 확인한다.
@Service("adminVoyageService")
@Transactional(readOnly = true)
public class AdminVoyageService {
    private static final Set<String> WRITABLE =
            Set.of(
                    "vesselId",
                    "voyageNumber",
                    "operationDate",
                    "scheduledDepartureAt",
                    "scheduledArrivalAt",
                    "onlineBookingClosesAt");
    private final VoyageRepository repository;
    private final JpaJson json;
    private final tools.jackson.databind.ObjectMapper mapper;
    private final VesselDeckRepository decks;
    private final ReservationRepository reservations;

    public AdminVoyageService(
            VoyageRepository repository, JpaJson json, tools.jackson.databind.ObjectMapper mapper,
            VesselDeckRepository decks, ReservationRepository reservations) {
        this.repository = repository;
        this.json = json;
        this.mapper = mapper;
        this.decks = decks;
        this.reservations = reservations;
    }

    // 운항 기준정보를 관리자 페이지 단위로 조회한다.
    public AdminPage<JsonNode> list(int page, int size) {
        return AdminPage.from(
                repository.findAll(PageRequest.of(page, size, Sort.by("id"))).map(json::view));
    }

    // 운항 기준정보 상세를 조회한다.
    public JsonNode detail(long id) {
        return json.view(repository.findById(id).orElseThrow(this::missing));
    }

    // 운항 등록 입력을 검증해 기준정보를 저장한다.
    @Transactional
    public JsonNode create(VoyageDto.Write input) {
        tools.jackson.databind.node.ObjectNode fields = mapper.valueToTree(input);
        fields.properties().stream()
                .filter(field -> field.getValue().isNull())
                .map(java.util.Map.Entry::getKey)
                .toList()
                .forEach(fields::remove);
        return write(null, fields);
    }

    // 운항 생성·수정에서 허용 필드만 반영한다.
    // 수정 시 행을 잠그며 누락 필드와 명시적 null을 구분한다.
    @Transactional
    public JsonNode write(Long id, JsonNode input) {
        if (!input.isObject()
                || input.isEmpty()
                || input.properties().stream()
                        .anyMatch(field -> !WRITABLE.contains(field.getKey()))) {
            throw new AdminRequestException(
                    HttpStatus.BAD_REQUEST, "INVALID_CATALOG_INPUT", "등록·수정할 항목을 확인해 주세요.");
        }
        Voyage entity =
                id == null
                        ? Voyage.createForAdmin()
                        : repository.findByIdForUpdate(id).orElseThrow(this::missing);
        Long previousVessel = entity.getVesselId();
        var previousDeparture = entity.getScheduledDepartureAt();
        var previousDeadline = entity.getOnlineBookingClosesAt();
        if (id != null && !"SCHEDULED".equals(entity.getStatus())) {
            throw new AdminRequestException(
                    HttpStatus.CONFLICT, "VOYAGE_ALREADY_STARTED", "시작한 운항 일정은 변경할 수 없습니다.");
        }
        if (input.has("vesselId"))
            entity.setVesselId(
                    input.get("vesselId").isNull() ? null : input.get("vesselId").asLong());
        if (input.has("voyageNumber"))
            entity.setVoyageNumber(
                    input.get("voyageNumber").isNull()
                            ? null
                            : input.get("voyageNumber").asString());
        if (input.has("operationDate"))
            entity.setOperationDate(
                    input.get("operationDate").isNull()
                            ? null
                            : java.time.LocalDate.parse(input.get("operationDate").asString()));
        if (input.has("scheduledDepartureAt"))
            entity.setScheduledDepartureAt(
                    input.get("scheduledDepartureAt").isNull()
                            ? null
                            : java.time.Instant.parse(
                                    input.get("scheduledDepartureAt").asString()));
        if (input.has("scheduledArrivalAt"))
            entity.setScheduledArrivalAt(
                    input.get("scheduledArrivalAt").isNull()
                            ? null
                            : java.time.Instant.parse(input.get("scheduledArrivalAt").asString()));
        // 관리자 지정 마감은 유지하고, null이면 출항 전날 한국 시간 23:59로 계산한다.
        // 기존 기본값인 항차만 출항 시각 변경에 맞춰 이동한다.
        if (input.has("onlineBookingClosesAt")) {
            entity.setOnlineBookingClosesAt(input.get("onlineBookingClosesAt").isNull() ? null
                    : java.time.Instant.parse(input.get("onlineBookingClosesAt").asString()));
        } else if (previousDeparture != null && previousDeadline != null
                && !java.util.Objects.equals(previousDeparture, entity.getScheduledDepartureAt())
                && (previousDeadline.equals(com.project.rampway.voyages.entity.Voyage.defaultOnlineBookingDeadline(previousDeparture))
                    || previousDeadline.equals(previousDeparture.minus(java.time.Duration.ofHours(1))))
                && entity.getScheduledDepartureAt() != null) {
            entity.setOnlineBookingClosesAt(com.project.rampway.voyages.entity.Voyage
                    .defaultOnlineBookingDeadline(entity.getScheduledDepartureAt()));
        }
        if (entity.getOnlineBookingClosesAt() == null) entity.setOnlineBookingClosesAt(entity.onlineBookingDeadline());
        if (entity.getScheduledDepartureAt() != null && entity.getOnlineBookingClosesAt() != null
                && entity.getOnlineBookingClosesAt().isAfter(entity.getScheduledDepartureAt())) {
            throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_POLICY", "온라인 예약 마감은 출항 시각 이하여야 합니다.");
        }
        boolean vesselChanged = !java.util.Objects.equals(previousVessel, entity.getVesselId());
        if (id != null && vesselChanged && reservations.existsByVoyageId(id)) {
            throw new AdminRequestException(HttpStatus.CONFLICT, "VOYAGE_HAS_RESERVATIONS",
                    "예약이 있는 운항은 선박을 변경할 수 없습니다.");
        }
        if (id == null || vesselChanged) {
            if (entity.getVesselId() == null || entity.getScheduledDepartureAt() == null) {
                throw new AdminRequestException(HttpStatus.BAD_REQUEST, "INVALID_VOYAGE_POLICY",
                        "선박과 출항 시간이 필요합니다.");
            }
            var active = decks.findByVesselId(entity.getVesselId()).stream()
                    .filter(deck -> "ACTIVE".equals(deck.getStatus())).toList();
            if (active.isEmpty() || active.stream().anyMatch(deck ->
                    deck.getUsableVehicleAreaMm2() == null || deck.getUsableVehicleAreaMm2() <= 0)) {
                throw new AdminRequestException(HttpStatus.CONFLICT, "CAPACITY_POLICY_UNAVAILABLE",
                        "활성 갑판의 실질 적재 가능 면적을 확인해 주세요.");
            }
            // 항차 생성 시 갑판별 차량 중량 예산도 고정해 이후 예약에 같은 기준을 적용한다.
            if (active.stream().anyMatch(deck ->
                    com.project.rampway.reservations.service.VesselLoadPolicyResolver.deckVehicleLimit(deck) == null)) {
                throw new AdminRequestException(HttpStatus.CONFLICT, "CAPACITY_POLICY_UNAVAILABLE",
                        "활성 갑판의 차량 중량 예산을 확인해 주세요.");
            }
            var policy = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
            var areas = policy.putArray("decks");
            active.stream().sorted(java.util.Comparator.comparing(
                    com.project.rampway.vessels.entity.VesselDeck::getId)).forEach(deck ->
                    areas.addObject().put("deckId", deck.getId())
                            .put("usableVehicleAreaMm2", deck.getUsableVehicleAreaMm2())
                            .put("vehicleLimitKg", com.project.rampway.reservations.service.VesselLoadPolicyResolver.deckVehicleLimit(deck)));
            policy.put("whitelistPercent", 10);
            policy.put("islandResidentPercent", 20);
            policy.put("whitelistReservedWeightKg", 0);
            policy.put("islandResidentReservedWeightKg", 0);
            entity.setVehicleSpacePolicySnapshot(policy);
            entity.setOnlineBookingClosesAt(entity.onlineBookingDeadline());
        }
        return json.view(repository.saveAndFlush(entity));
    }

    private AdminRequestException missing() {
        return new AdminRequestException(
                HttpStatus.NOT_FOUND, "RESOURCE_NOT_FOUND", "기준정보를 찾을 수 없습니다.");
    }
}
