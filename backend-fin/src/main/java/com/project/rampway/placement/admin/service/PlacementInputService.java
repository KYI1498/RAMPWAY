package com.project.rampway.placement.admin.service;

import com.project.rampway.common.json.JpaJson;
import com.project.rampway.members.repository.VesselAssignmentRepository;
import com.project.rampway.reservations.repository.ReservationRepository;
import com.project.rampway.reservations.repository.ReservationVehicleRepository;
import com.project.rampway.vessels.repository.VesselDeckRepository;
import com.project.rampway.vessels.repository.VesselRepository;
import com.project.rampway.voyages.repository.VoyageRepository;
import com.project.rampway.voyages.repository.VoyageStopRepository;
import com.project.rampway.voyages.repository.VoyageSegmentRepository;
import com.project.rampway.voyages.entity.VoyageSegment;
import com.project.rampway.vehicles.repository.VehicleModelRepository;
import com.project.rampway.stowage.v74.HeightZoneProfile;
import com.project.rampway.stowage.v74.V74VehicleModelClassifier;

import org.springframework.stereotype.Service;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Optional;

// 담당 선박의 제원·갑판·유효 예약 차량을 모아 AI 추천과 배치 검증에 사용할 입력을 구성한다.
@Service
public class PlacementInputService {
    private final VoyageStopRepository stops;
    private final VoyageRepository voyages;
    private final VesselRepository vessels;
    private final VesselDeckRepository decks;
    private final VesselAssignmentRepository assignments;
    private final ReservationRepository reservations;
    private final ReservationVehicleRepository vehicles;
    private final JpaJson json;
    private final ObjectMapper mapper;
    private final VehicleModelRepository vehicleModels;
    private final com.project.rampway.vehicles.repository.VehicleRepository registeredVehicles;
    private final VoyageSegmentRepository segments;

    public PlacementInputService(
            VoyageStopRepository stops,
            VoyageRepository voyages,
            VesselRepository vessels,
            VesselDeckRepository decks,
            VesselAssignmentRepository assignments,
            ReservationRepository reservations,
            ReservationVehicleRepository vehicles,
            JpaJson json,
            ObjectMapper mapper,
            VehicleModelRepository vehicleModels,
            com.project.rampway.vehicles.repository.VehicleRepository registeredVehicles,
            VoyageSegmentRepository segments) {
        this.stops = stops;
        this.voyages = voyages;
        this.vessels = vessels;
        this.decks = decks;
        this.assignments = assignments;
        this.reservations = reservations;
        this.vehicles = vehicles;
        this.json = json;
        this.mapper = mapper;
        this.vehicleModels = vehicleModels;
        this.registeredVehicles = registeredVehicles;
        this.segments = segments;
    }

    // 배치 입력 계약은 유지하고 장면 응답에만 차량 마스터의 외형 키를 추가한다.
    public void attachVisualModelKeys(JsonNode vehicles) {
        var ids = new java.util.HashSet<Long>();
        for (var vehicle : vehicles) {
            var id = vehicle.path("vehicleModelId");
            if (id.isIntegralNumber() && id.asLong() > 0) ids.add(id.asLong());
        }
        var keys = new java.util.HashMap<Long, String>();
        if (!ids.isEmpty()) {
            for (var model : vehicleModels.findAllById(ids)) {
                String key = model.getVisualModelKey();
                // 시연 시드의 정확한 모델명만 화면용 외형에 연결한다. DB 제원은 변경하지 않는다.
                if (key == null || key.isBlank()) {
                    String name = model.getModelName();
                    if ("S40-TEST-20261228-SMALL".equals(name) || "S40-DEMO-20261230-SMALL".equals(name)
                            || "S40-DEMO-20261224-SMALL".equals(name)) key = "compact_car";
                    if ("S40-TEST-20261228-MEDIUM".equals(name) || "S40-DEMO-20261230-MEDIUM".equals(name)
                            || "S40-DEMO-20261224-MEDIUM".equals(name)) key = "sedan";
                }
                keys.put(model.getId(), key);
            }
        }
        for (var node : vehicles) {
            if (!(node instanceof ObjectNode vehicle)) continue;
            var id = vehicle.path("vehicleModelId");
            var key = id.isIntegralNumber() ? keys.get(id.asLong()) : null;
            if (key == null || key.isBlank()) vehicle.putNull("visualModelKey");
            else vehicle.put("visualModelKey", key.trim());
        }
    }

    // 화면 표시용 외형만 연결한다. 배치 입력과 화이트리스트 자격 판정은 변경하지 않는다.
    public void attachServiceDisplayModels(JsonNode vehicles) {
        var sceneIds = new java.util.HashSet<Long>();
        for (var node : vehicles) {
            if (node.path("id").isIntegralNumber()) sceneIds.add(node.path("id").asLong());
        }
        var eligible = new java.util.HashSet<Long>();
        if (!sceneIds.isEmpty()) {
            this.vehicles.findAllById(sceneIds).forEach(vehicle -> {
                if (vehicle.getWhitelistVehicleId() != null && vehicle.getWhitelistVerifiedAt() != null)
                    eligible.add(vehicle.getId());
            });
        }
        for (var node : vehicles) {
            if (node instanceof ObjectNode vehicle && eligible.contains(node.path("id").asLong(-1)))
                vehicle.put("displayWhitelistEligible", true);
        }
        var ids = new java.util.HashSet<Long>();
        for (var vehicle : vehicles) {
            if ("WHITELIST".equals(vehicle.path("allocatedSpacePool").asString())
                    && vehicle.path("whitelistVehicleId").isIntegralNumber()) {
                ids.add(vehicle.path("whitelistVehicleId").asLong());
            }
        }
        if (ids.isEmpty()) return;
        var registered = new java.util.HashMap<Long, com.project.rampway.vehicles.entity.Vehicle>();
        registeredVehicles.findAllById(ids).forEach(v -> registered.put(v.getId(), v));
        var modelIds = registered.values().stream().map(v -> v.getVehicleModelId())
                .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toSet());
        var names = new java.util.HashMap<Long, String>();
        vehicleModels.findAllById(modelIds).forEach(m -> names.put(m.getId(), m.getModelName()));
        for (var node : vehicles) {
            if (!(node instanceof ObjectNode vehicle)
                    || !"WHITELIST".equals(node.path("allocatedSpacePool").asString())
                    || !node.path("whitelistVehicleId").isIntegralNumber()) continue;
            var registeredVehicle = registered.get(node.path("whitelistVehicleId").asLong());
            if (registeredVehicle == null) continue;
            String name = names.getOrDefault(registeredVehicle.getVehicleModelId(), "")
                    .toLowerCase(java.util.Locale.ROOT);
            String key = "POSTAL".equals(registeredVehicle.getWhitelistType()) ? "postal_van"
                    : name.contains("구급차") || name.contains("ambulance") ? "ambulance"
                    : name.contains("경찰차") || name.contains("police") ? "police_car"
                    : name.contains("택배") || name.contains("parcel") ? "parcel_truck" : null;
            if (key != null) vehicle.put("displayModelKey", key);
        }
    }

    // 예약 저장과 같은 출항 구간 행을 잠가 입력 확인과 해제를 직렬화한다.
    public Optional<VoyageSegment> lockCurrentStopSegment(long voyage, int stopOrder) {
        return segments.lockBookingSegments(voyage, stopOrder, stopOrder + 1).stream().findFirst();
    }

    public void attachSegmentRevisions(ObjectNode snapshot, long voyage) {
        var revisions = snapshot.putArray("segmentRevisions");
        for (var row : segments.placementRevisions(voyage))
            revisions.addObject().put("segmentId", ((Number) row[0]).longValue())
                    .put("revision", ((Number) row[1]).longValue());
    }

    public void flushSegments() { segments.flush(); }

    public void lockVoyageSegments(long voyage) {
        segments.lockBookingSegments(voyage, 0, Integer.MAX_VALUE);
    }

    // 활성 선박 배정에 속한 기항지와 배치 변경 가능 상태를 조회한다.
    public Optional<StopScope> findAssignedStop(long actor, long stop, boolean lock) {
        return (lock ? stops.findByIdForUpdate(stop) : stops.findById(stop))
                .flatMap(
                        s ->
                                (lock
                                                ? voyages.findByIdForUpdate(s.getVoyageId())
                                                : voyages.findById(s.getVoyageId()))
                                        .filter(
                                                v ->
                                                        assignments
                                                                .existsByMemberIdAndVesselIdAndEndedAtIsNull(
                                                                        actor, v.getVesselId()))
                                        .map(
                                                v ->
                                                        new StopScope(
                                                                s.getId(),
                                                                v.getId(),
                                                                v.getVesselId(),
                                                                s.getStopOrder(),
                                                                s.getRampClosedAt() == null && !List.of(
                                                                                        "DEPARTED",
                                                                                        "COMPLETED",
                                                                                        "CANCELLED")
                                                                                .contains(
                                                                                        s
                                                                                                .getStatus())
                                                                        && !List.of(
                                                                                        "COMPLETED",
                                                                                        "CANCELLED")
                                                                                .contains(
                                                                                        v
                                                                                                .getStatus()))));
    }

    public long voyageForStop(long stop) {
        return stops.findById(stop).orElseThrow().getVoyageId();
    }

    // 내부 자동 작업에 한해 기항지와 항차의 현재 상태를 잠금으로 확인한다.
    public Optional<StopScope> findSystemStop(long stop, long voyage) {
        return stops.findByIdForUpdate(stop)
                .filter(s -> s.getVoyageId() == voyage)
                .filter(s -> stops.findByVoyageIdOrderByStopOrder(voyage).stream()
                        .filter(first -> first.getScheduledDepartureAt() != null)
                        .findFirst().map(first -> first.getId().equals(stop)).orElse(false))
                .flatMap(s -> voyages.findByIdForUpdate(voyage)
                        .filter(v -> java.util.List.of("SCHEDULED", "BOARDING", "DELAYED").contains(v.getStatus()))
                        .filter(v -> v.getOnlineBookingClosesAt() != null
                                && !v.getOnlineBookingClosesAt().isAfter(java.time.Instant.now())
                                && v.getScheduledDepartureAt().isAfter(java.time.Instant.now())
                                && v.getVehicleSpacePolicySnapshot() != null)
                        .map(v -> new StopScope(s.getId(), v.getId(), v.getVesselId(), s.getStopOrder(),
                                s.getRampClosedAt() == null && !java.util.List.of("DEPARTED", "COMPLETED", "CANCELLED")
                                        .contains(s.getStatus()))));
    }

    public String rampState(long stop) {
        return stops.findById(stop).orElseThrow().getRampState();
    }

    public boolean rampFinalized(long stop) {
        return stops.findById(stop).orElseThrow().getRampClosedAt() != null;
    }

    // 배치 입력에 사용할 선박 제원을 조회한다.
    public JsonNode findVessel(long id) {
        return json.view(vessels.findById(id).orElseThrow());
    }

    // 선박·갑판 구성이 배치 저장 중 바뀌지 않도록 관련 행을 잠근다.
    public void lockLayout(long id) {
        vessels.findByIdForUpdate(id).orElseThrow();
        decks.findByVesselId(id).forEach(d -> decks.findByIdForUpdate(d.getId()).orElseThrow());
    }

    // 선택한 기항지와 무관하게 항차 전체의 유효 예약 도착 범위를 조회한다.
    public Integer lastBookedStopOrder(long voyage) {
        return reservations.findByVoyageId(voyage).stream()
                .filter(r -> List.of("CONFIRMED", "PARTIALLY_CANCELLED").contains(r.getStatus()))
                .map(r -> r.getAlightingStopOrder())
                .filter(java.util.Objects::nonNull)
                .max(Integer::compareTo).orElse(null);
    }

    // 기항지 이후 유효한 예약 차량에 구간 순서·실측 우선 중량을 연결한다.
    public List<JsonNode> findVehicles(long voyage, int order) {
        var bookings =
                reservations.findByVoyageId(voyage).stream()
                        .collect(java.util.stream.Collectors.toMap(r -> r.getId(), r -> r));
        return vehicles.findByVoyageId(voyage).stream()
                .filter(
                        v ->
                                bookings.containsKey(v.getReservationId())
                                        && ("LOADED".equals(v.getStatus()) ||
                                            List.of("CONFIRMED", "PARTIALLY_CANCELLED")
                                                .contains(bookings.get(v.getReservationId()).getStatus()))
                                        && ("LOADED".equals(v.getStatus()) ||
                                            bookings.get(v.getReservationId()).getAlightingStopOrder() >= order)
                                        && List.of("RESERVED", "CHECKED_IN", "LOADED")
                                                .contains(v.getStatus()))
                .map(
                        v -> {
                            var result = (tools.jackson.databind.node.ObjectNode) json.view(v);
                            var booking = bookings.get(v.getReservationId());
                            result.put("boardingStopOrder", booking.getBoardingStopOrder());
                            result.put("alightingStopOrder", booking.getAlightingStopOrder());
                            result.set(
                                    "weightKg",
                                    mapper.valueToTree(
                                            v.getActualWeightKg() == null
                                                    ? v.getWeightKg()
                                                    : v.getActualWeightKg()));
                            return (JsonNode) result;
                        })
                .toList();
    }

    // 배치 대상 선박에서 ACTIVE인 갑판만 조회한다.
    public List<JsonNode> findActiveDecks(long id) {
        return decks.findByVesselId(id).stream()
                .filter(d -> "ACTIVE".equals(d.getStatus()))
                .map(json::view)
                .toList();
    }

    // 기존 가상 갑판에 계약이 없을 때만 DB 제원에서 V7.4 입력 계약을 구성한다.
    // 실제 geometry는 이후 어댑터가 별도로 검사하며 DB에는 저장하지 않는다.
    public void attachVirtualContract(JsonNode decks, JsonNode vehicles) {
        attachVirtualContract(decks, vehicles, null);
    }

    // 운영 대상과 전체 예약 목록을 함께 사용해 작업 입력의 모델 계약을 구성한다.
    public void attachVirtualContract(JsonNode decks, JsonNode vehicles, JsonNode fullManifest) {
        if (!decks.isArray() || decks.size() != 1) return;
        var deck = (tools.jackson.databind.node.ObjectNode) decks.get(0);
        var layout = deck.path("layoutData");
        var boundary = layout.path("boundary");
        boolean centered = boundary.isArray() && boundary.size() > 0
                && boundary.get(0).isArray() && boundary.get(0).size() == 2
                && boundary.get(0).get(0).asInt() == -6400
                && boundary.get(0).get(1).asInt() == 0;
        // 중심 원점 갑판도 DB 차량 계약을 사용한다. 형상 검증은 어댑터에서 별도로 수행한다.
        if (!(layout instanceof tools.jackson.databind.node.ObjectNode object)
                || (!layout.path("virtual_deck").asBoolean(false) && !centered)
                || !"STERN_40".equals(layout.path("profile").asString())
                || (!centered && !layout.path("v74").isMissingNode()
                    && !"RAMPWAY_SIGNED_VIRTUAL_V1".equals(layout.path("v74").path("sourceContract").asString()))) return;
        var capacity = deck.path("maxWeightKg");
        if (!capacity.isNumber() || capacity.decimalValue().signum() <= 0
                || capacity.decimalValue().compareTo(java.math.BigDecimal.valueOf(175277)) > 0) return;
        var ids = new java.util.HashSet<Long>();
        for (var rows : new JsonNode[]{vehicles, fullManifest}) {
            if (rows == null || !rows.isArray()) continue;
            for (var vehicle : rows) {
                var id = vehicle.path("vehicleModelId");
                if (id.isIntegralNumber() && id.asLong() > 0) ids.add(id.asLong());
            }
        }
        var contract = object.putObject("v74");
        contract.put("sourceContract", "RAMPWAY_SIGNED_VIRTUAL_V1");
        contract.put("profileId", "STERN_40");
        contract.put("geometryFingerprint", HeightZoneProfile.STERN_40.geometryFingerprint);
        contract.put("coordinateContract", "X_FROM_PORT_6400_Y_FROM_BOW");
        contract.put("capRatio", capacity.decimalValue().divide(
                java.math.BigDecimal.valueOf(175277), java.math.MathContext.DECIMAL128));
        var types = contract.putObject("vehicleTypes");
        var dimensions = contract.putObject("vehicleDimensions");
        for (var model : vehicleModels.findAllById(ids)) {
            var type = V74VehicleModelClassifier.classify(model);
            if (type == null) continue;
            String id = model.getId().toString();
            types.put(id, type.name());
            dimensions.putObject(id).put("lengthMm", model.getLengthMm())
                    .put("widthMm", model.getWidthMm()).put("heightMm", model.getHeightMm());
        }
    }
    // V7.4는 전체 방문 순서와 전체 예약 manifest를 입력으로 받는다.
    public List<JsonNode> findRoute(long voyage) {
        return stops.findByVoyageIdOrderByStopOrderAsc(voyage).stream()
                .map(json::view)
                .toList();
    }

    // 고객 미리보기에서도 항차와 기항지가 같은지 확인하고 버전을 직렬화한다.
    public StopScope previewStop(long voyage, long stop) {
        var s = stops.findByIdForUpdate(stop).orElseThrow();
        if (s.getVoyageId() != voyage) throw new IllegalArgumentException("Voyage stop mismatch");
        var v = voyages.findById(voyage).orElseThrow();
        return new StopScope(stop, voyage, v.getVesselId(), s.getStopOrder(), false);
    }

    public record StopScope(long id, long voyage, long vessel, int order, boolean writable) {}
}
