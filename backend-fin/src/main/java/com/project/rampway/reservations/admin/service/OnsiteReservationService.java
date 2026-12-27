package com.project.rampway.reservations.admin.service;

import static com.project.rampway.reservations.admin.service.AdminRequestExceptionFactory.conflict;

import com.project.rampway.common.exception.AdminRequestException;
import com.project.rampway.members.admin.service.AdminScopeService;
import com.project.rampway.placement.admin.service.PlacementEngineClient;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Booking;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Quote;
import com.project.rampway.reservations.admin.dto.OnsiteBooking.Reservation;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.UUID;

// 현장·모든 관리자 역할의 접수를 공유한다. 범위 검사 → 운임/전체 차량 판정 → 잠금 후 재검사 → 저장 순서다.
// 일반 고객의 온라인 예약 서비스와 분리하며, 관리자 접수의 기존 ONSITE 채널·마감 정책을 유지한다.
@Service
public class OnsiteReservationService {
    private final AdminScopeService scopes;
    private final com.project.rampway.reservations.service.BatchVehicleBookingService batches;
    private final OnsiteFareService fares;
    private final OnsiteReservationStore reservations;
    private final PlacementEngineClient engine;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final TransactionTemplate snapshotTransaction;

    public OnsiteReservationService(
            AdminScopeService scopes,
            OnsiteFareService fares,
            OnsiteReservationStore reservations,
            PlacementEngineClient engine,
            ObjectMapper json,
            PlatformTransactionManager manager, com.project.rampway.reservations.service.BatchVehicleBookingService batches) {
        this.scopes = scopes;
        this.batches = batches;
        this.fares = fares;
        this.reservations = reservations;
        this.engine = engine;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.snapshotTransaction = new TransactionTemplate(manager);
        this.snapshotTransaction.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        this.snapshotTransaction.setReadOnly(true);
    }

    // 담당 기항지·구간별 정원·중량·운임과 가상 배치 가능 여부를 확인한다.
    // 이 단계에서는 예약을 저장하지 않는다.
    public Quote availability(long actor, Booking input) {
        // 읽기 스냅샷에서 운임·공간·배치 입력을 모은 뒤 배치 계산을 수행한다. 아직 예약 행은 생성하지 않는다.
        var snapshot = snapshotTransaction.execute(status -> snapshot(actor, input));
        validatePlacement(snapshot);
        return snapshot.quote();
    }

    // 관리자와 요청 키로 중복 접수를 구분한다.
    // AI 확인 후 운항·갑판을 잠그고 입력·운임을 재검사하여 ONSITE 예약을 저장한다.
    public Reservation create(long actor, String key, Booking input) {
        if (input == null || input.boardingStopId() == null) {
            throw AdminRequestExceptionFactory.invalidRequest();
        }
        String number =
                "ONS-"
                        + UUID.nameUUIDFromBytes(
                                (actor + ":" + key).getBytes(StandardCharsets.UTF_8));
        JsonNode request = json.valueToTree(input);
        // 이미 처리한 요청이면 AI 재검증이나 예약 재생성 없이 이전 접수 결과를 반환한다.
        Reservation replay = transaction.execute(status -> replay(actor, number, input, request));
        if (replay != null) {
            return replay;
        }
        var snapshot = snapshotTransaction.execute(status -> snapshot(actor, input));
        if (input.expectedTotalAmount() == null
                || input.expectedTotalAmount() != snapshot.quote().totalAmount()) {
            throw conflict("FARE_CHANGED", "현재 운임으로 다시 확인해 주세요.");
        }
        validatePlacement(snapshot);
        return transaction.execute(
                status -> {
                    // 같은 관리자의 중복 접수를 먼저 직렬화한 뒤 저장 직전에 예약 존재 여부와 운임·배치 입력을 다시 확인한다.
                    reservations.lockRequest(actor);
                    Reservation existing = replay(actor, number, input, request);
                    if (existing != null) {
                        return existing;
                    }
                    scopes.requireBookingStop(actor, input.boardingStopId());
                    reservations.lockVoyage(input.voyageId());
                    reservations.lockLayout(input.voyageId());
                    // lock=true는 온라인과 같은 구간 행을 용량 계산 전에 잠근다. 조회 때 남았던 자리를 재사용하지 않는다.
                    var priced = fares.price(input, true);
                    var allocations = prepareVehicles(actor, input);
                    var current = allocations == null ? reservations.placementInput(input, priced) : batches.engineInput(allocations);
                    // 엔진 검증 이후 입력/운임/정책이 달라졌다면 ONSITE_INPUT_CHANGED로 재조회를 요구한다.
                    if (!snapshot.placement().equals(current)
                            || snapshot.quote().totalAmount() != priced.quote().totalAmount()
                            || !java.util.Objects.equals(snapshot.fingerprint(), allocations == null ? null : allocations.fingerprint())) {
                        throw conflict("ONSITE_INPUT_CHANGED", "예약이나 갑판 정보가 변경되었습니다. 다시 조회해 주세요.");
                    }
                    return reservations.insert(actor, number, input, priced, request, allocations);
                });
    }

    private Reservation replay(long actor, String number, Booking input, JsonNode request) {
        // 이미 성공한 요청이어도 배정 종료·권한 회수 후에는 결과를 재사용할 수 없다.
        scopes.requireBookingStop(actor, input.boardingStopId());
        return reservations
                .existing(number, request)
                .map(
                        row -> {
                            if (row.path("createdBy").asLong() != actor
                                    || !row.path("requestMatches").asBoolean()) {
                                throw conflict(
                                        "IDEMPOTENCY_KEY_CONFLICT", "같은 요청 키에 다른 예약 정보가 전달되었습니다.");
                            }
                            return new Reservation(
                                    row.path("id").asLong(),
                                    row.path("reservationNumber").asString(),
                                    row.path("totalAmount").asLong(),
                                    row.path("status").asString());
                        })
                .orElse(null);
    }

    private Snapshot snapshot(long actor, Booking input) {
        // 승선 기항지는 권한 확인용이며, 항차·승하선 관계와 허용 여부는 운임/구간 검사에서 추가 확인한다.
        if (input == null || input.boardingStopId() == null) {
            throw AdminRequestExceptionFactory.invalidRequest();
        }
        scopes.requireBookingStop(actor, input.boardingStopId());
        var priced = fares.price(input, false);
        var allocations = prepareVehicles(actor, input);
        return new Snapshot(priced.quote(), allocations == null ? reservations.placementInput(input, priced) : batches.engineInput(allocations),
                priced.vehicles().size(), allocations == null ? null : allocations.fingerprint());
    }

    // 추가 차량이 모두 포함된 추천 후보를 찾아 제약조건 검증까지 통과해야 현장 예약 가능으로 판단한다.
    private void validatePlacement(Snapshot snapshot) {
        if (snapshot.newVehicles() == 0) {
            return;
        }
        if (snapshot.placement().has("batchVehicleIds")) {
            batches.validatePlacement(snapshot.placement());
            return;
        }
        JsonNode response = engine.request("recommend", snapshot.placement());
        var candidates = response.path("candidates");
        if (!candidates.isArray()) {
            throw new AdminRequestException(
                    HttpStatus.BAD_GATEWAY,
                    "INVALID_PLACEMENT_ENGINE_RESPONSE",
                    "가상 배치 후보가 응답에 없습니다.");
        }
        for (var candidate : candidates) {
            var placements = candidate.path("placements");
            if (!placements.isArray()) {
                continue;
            }
            var placed = new HashSet<Long>();
            placements.forEach(move -> placed.add(move.path("reservationVehicleId").asLong()));
            boolean complete = true;
            for (int i = 1; i <= snapshot.newVehicles(); i++) {
                complete &= placed.contains(-(long) i);
            }
            if (complete) {
                ObjectNode validationInput = snapshot.placement().deepCopy();
                validationInput.set("placements", placements);
                JsonNode validation = engine.request("validate", validationInput);
                if (validation.path("valid").isBoolean() && validation.path("valid").asBoolean()) {
                    return;
                }
            }
        }
        throw conflict("ONSITE_PLACEMENT_UNAVAILABLE", "차량이 배치 제약조건을 충족하지 못합니다.");
    }

    private com.project.rampway.reservations.service.BatchVehicleBookingService.Prepared prepareVehicles(long actor, Booking input) {
        if (input.vehicles().isEmpty()) return null;
        // 현장 예약은 비회원으로 검증한다. 개인 회원 소유 차량이나 도서민 자격을 임의로 연결하지 않는다.
        // 소유 회원이 없는 기관 화이트리스트 차량만 번호판·모델·유효기간 확인 후 보호 공간을 사용할 수 있다.
        var guest = new com.project.rampway.security.SessionPrincipal(null, null, com.project.rampway.security.Role.GUEST,
                "CREATE", input.bookerEmail(), null);
        var vehicles = input.vehicles().stream().map(v -> new com.project.rampway.reservations.dto.ReservationDtos.VehicleInput(
                v.plateNumber(), v.vehicleModelId(), null, v.driverPassengerIndex(), 0)).toList();
        return batches.prepareOnsite(guest, new com.project.rampway.reservations.dto.ReservationDtos.LegSelection(
                input.voyageId(), input.boardingStopId(), input.disembarkingStopId()), input.passengers().size(), vehicles);
    }

    private record Snapshot(Quote quote, ObjectNode placement, int newVehicles, String fingerprint) {}
}
