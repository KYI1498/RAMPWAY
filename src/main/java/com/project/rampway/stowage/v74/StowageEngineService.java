package com.project.rampway.stowage.v74;

import com.project.rampway.common.exception.AdminRequestException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/** Explicitly gated bridge: geometry and vehicle classes must be certified by the operator. */
@Service
public final class StowageEngineService {
    private final ObjectMapper json;

    public StowageEngineService(ObjectMapper json) { this.json = json; }

    private static AdminRequestException rejected(String code, String reason) {
        return new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, code, reason);
    }
    private static void require(boolean condition, String code, String message) {
        if (!condition) throw rejected(code, message);
    }
    private static long integer(JsonNode node, String key) {
        JsonNode value = node.path(key);
        require(value.isIntegralNumber() && value.canConvertToLong(), "INVALID_ENGINE_INPUT", key);
        return value.asLong();
    }
    private static int number(JsonNode node, String key) {
        long value = integer(node, key);
        require(value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE, "INVALID_ENGINE_INPUT", key);
        return (int)value;
    }

    private record Context(long deckId, List<StowageEngine.Vehicle> vehicles,
                           ReservationWitness.Fixture fixture, ZonePlan.Grid grid,
                           int order, String mode, Map<Long, ZonePlan.Car> retained, double capacity) {}

    // 갑판·차종·운항 구간·중량을 검사하고 이미 선적한 차량의 실제 좌표를 고정 입력으로 만든다.
    private Context prepare(JsonNode input) {
        require(HeightZoneProfile.JOB == HeightZoneProfile.STERN_40,
                "PROFILE_NOT_CONFIGURED", "Start with -Drampway.height=STERN_40.");
        String mode = input.path("executionMode").asString();
        require(mode.equals("VIRTUAL") || mode.equals("FINAL") || mode.equals("REARRANGEMENT"), "UNSUPPORTED_MODE", mode);
        JsonNode decks = input.path("decks");
        require(decks.isArray() && decks.size() == 1, "DECK_PROFILE_UNVERIFIED", "One certified deck required.");
        JsonNode deck = decks.get(0);
        JsonNode contract = deck.path("layoutData").path("v74");
        require(number(deck, "lengthMm") == 50200 && number(deck, "widthMm") == 12800 &&
                contract.path("profileId").asString().equals("STERN_40") &&
                contract.path("geometryFingerprint").asString().equals(HeightZoneProfile.STERN_40.geometryFingerprint) &&
                contract.path("coordinateContract").asString().equals("X_FROM_PORT_6400_Y_FROM_BOW"),
                "DECK_PROFILE_UNVERIFIED", "Deck geometry, obstacles and coordinate contract require verification.");
        JsonNode route = input.path("route");
        require(route.isArray() && route.size() > 1, "ROUTE_REQUIRED", "Full visit order required.");
        List<JsonNode> visits = new ArrayList<>(); route.forEach(visits::add);
        visits.sort(Comparator.comparingInt(row -> number(row, "stopOrder")));
        Map<Integer,Integer> ordinal = new LinkedHashMap<>();
        for (int i = 0; i < visits.size(); i++) {
            int stopOrder = number(visits.get(i), "stopOrder");
            require(ordinal.putIfAbsent(stopOrder, i) == null, "INVALID_ROUTE", "Duplicate visit.");
        }
        Integer current = ordinal.get(number(input, "currentStopOrder"));
        require(current != null, "INVALID_ROUTE", "Current visit is missing.");
        JsonNode full = input.path("fullManifest");
        require(full.isArray(), "INCOMPLETE_MANIFEST", "Complete confirmed booking list required.");
        Set<Long> ids = new HashSet<>();
        List<StowageEngine.Vehicle> vehicles = new ArrayList<>();
        var retained = new LinkedHashMap<Long, ZonePlan.Car>();
        for (JsonNode row : full) {
            long id = integer(row, "id");
            require(id > 0 && ids.add(id), "INVALID_VEHICLE_ID", "Duplicate vehicle ID.");
            Integer board = ordinal.get(number(row, "boardingStopOrder"));
            Integer exit = ordinal.get(number(row, "alightingStopOrder"));
            require(board != null && exit != null && board < exit,
                    "INVALID_OD", "Reservation visit order is invalid.");
            String status = row.path("status").asString();
            if (Set.of("NO_SHOW", "CANCELLED", "UNLOADED").contains(status)) continue;
            require(exit > current, "UNCONFIRMED_UNLOAD", "Confirm due discharges before planning.");
            require(board >= current || status.equals("LOADED"), "UNCONFIRMED_OCCUPANCY", "Earlier boarding requires confirmed occupancy.");
            if (!mode.equals("VIRTUAL") && board == current && !status.equals("LOADED"))
                require(status.equals("CHECKED_IN") && row.path("actualWeightKg").isNumber() &&
                        !row.path("yardState").asString().equals("TEMP_EXIT"),
                        "MEASUREMENT_REQUIRED", "Current vehicles need completed check-in and weighing.");
            JsonNode kinds = contract.path("vehicleTypes");
            JsonNode modelId = row.path("vehicleModelId");
            String model = modelId.isString() ? modelId.asString()
                    : modelId.isIntegralNumber() ? modelId.toString() : "";
            String kind = kinds.path(model).asString("");
            VehicleType type;
            try { type = VehicleType.valueOf(kind); }
            catch (IllegalArgumentException error) {
                throw rejected("UNMAPPED_VEHICLE_TYPE", "Vehicle model needs an explicit V7.4 type.");
            }
            PriorityType priority = switch (row.path("allocatedSpacePool").asString()) {
                case "WHITELIST" -> PriorityType.WHITELIST;
                case "ISLAND_RESIDENT" -> PriorityType.RESIDENT;
                case "GENERAL" -> PriorityType.GENERAL;
                default -> throw rejected("UNMAPPED_PRIORITY", "Unknown allocation pool.");
            };
            JsonNode weight = !mode.equals("VIRTUAL") && (board == current || status.equals("LOADED")) ? row.path("actualWeightKg") : row.path("weightKg");
            require(weight.isNumber() && Double.isFinite(weight.asDouble()) && weight.asDouble() > 0
                    && weight.asDouble()<=input.path("vessel").path("maxVehicleWeightKg").asDouble(),
                    "INVALID_WEIGHT", "Vehicle weight must satisfy the vessel limit.");
            var vehicle = new StowageEngine.Vehicle(id, type, priority,
                    number(row,"lengthMm"), number(row,"widthMm"), number(row,"heightMm"),
                    weight.asDouble(), board, exit);
            vehicles.add(vehicle);
            if (status.equals("LOADED")) {
                JsonNode position = row.path("actualPosition");
                require(board <= current && position.path("deckId").asLong(-1) == integer(deck,"id")
                        && position.path("xMm").isNumber() && position.path("yMm").isNumber()
                        && position.path("rotationDeg").asInt(-1) == 0,
                        "LOADED_POSITION_REQUIRED", "Confirmed deck and coordinates are required.");
                retained.put(id, new ZonePlan.Car(vehicle, position.path("xMm").asDouble()-6400,
                        position.path("yMm").asDouble(), 0, List.of()));
            }
        }
        double capacity=Math.min(175277,deck.path("maxWeightKg").asDouble());
        for(int at=current;at<visits.size();at++) {
            final int leg=at;
            require(vehicles.stream().filter(v->v.board()<=leg && v.exit()>leg).mapToDouble(StowageEngine.Vehicle::kg).sum()<=capacity,
                    "CAPACITY_EXCEEDED","Confirmed and future vehicles exceed a voyage leg capacity.");
        }
        var stops = IntStream.range(0, visits.size()).mapToObj(i ->
                new MultiStopPlanner.Stop(i, String.valueOf(integer(visits.get(i),"id")),
                        vehicles.stream().filter(v -> v.board() == i).toList())).toList();
        var fixture = new ReservationWitness.Fixture("BACKEND", 0, "V7.4", "STERN_40",
                stops, MultiStopPlanner.State.empty());
        var grid = LegPlanner.grid(3, 4, 24000, 0);
        return new Context(integer(deck,"id"), List.copyOf(vehicles), fixture, grid, current, mode,
                Map.copyOf(retained), capacity);
    }

    private IncrementalPlanner.Candidate solve(Context context) {
        var choices = new HashMap<Long,List<ZonePlan.Car>>();
        for (var vehicle : context.vehicles())
            choices.put(vehicle.id(), LegPlanner.choices(context.grid(), vehicle, List.of(), null, 28100));
        var sorted = context.vehicles().stream()
                .sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
        var seed = PartialPlacementSearch.search(context.fixture(), context.grid(), sorted,
                choices, 8, 5000, 500, 1500, 30000);
        IncrementalPlanner.Candidate candidate = null;
        if (seed.schedule() != null && seed.replay() != null && seed.replay().status().equals("VALID_PLAN")) {
            FreeSpaceVoyage.verifyReplay(context.fixture(), seed.schedule(), seed.replay());
            var planner = new IncrementalPlanner(0, Map.of());
            candidate = planner.plan(seed.schedule(), context.vehicles(), null);
            if (candidate != null) planner.verify(candidate.schedule(), candidate.proof(), context.vehicles());
        }
        var root = RootLayoutSearch.search(context.fixture(), context.grid(), context.vehicles());
        if (root.schedule() != null && root.proof() != null
                && (candidate == null || RootLayoutSearch.better(root.schedule(), candidate.schedule()))) {
            FreeSpaceVoyage.verifyReplay(context.fixture(), root.schedule(), root.proof());
            candidate = new IncrementalPlanner.Candidate(root.schedule(), root.proof().events(),
                    ZonePlan.value(root.schedule()).legs().getFirst(), "ROOT_BALANCED");
        }
        require(candidate != null, "NO_VALID_PLAN_FOUND", "현재 탐색에서 해를 찾지 못함");
        return candidate;
    }

    // 확정 좌표는 움직이지 않고 현재 기항지 이후의 입출차 경로를 함께 검증한다.
    private final class SuffixSearch {
        final Context context;
        final Map<Long, ZonePlan.Car> assigned = new LinkedHashMap<>();
        final Map<Long, Integer> requestedOrders = new HashMap<>();
        final List<StowageEngine.Vehicle> pending;
        final long deadline = System.nanoTime() + 10_000_000_000L;
        int attempts;
        List<FreeSpaceAccess.Proof> proof;

        // 고정된 차량 좌표를 먼저 등록하고 검증 요청의 차량 누락·순서 중복·좌표 변경을 차단한다.
        SuffixSearch(Context context, JsonNode rows) {
            this.context = context;
            assigned.putAll(context.retained());
            if (rows != null) {
                require(rows.isArray(), "INVALID_PLACEMENT", "Placements must be an array.");
                var expected = new HashMap<Long, StowageEngine.Vehicle>();
                context.vehicles().stream().filter(v -> v.board() <= context.order())
                        .forEach(v -> expected.put(v.id(), v));
                var seen = new HashSet<Long>();
                var orders = new HashSet<Integer>();
                for (var row : rows) {
                    long id = row.path("reservationVehicleId").asLong(-1);
                    var vehicle = expected.get(id);
                    int order = row.path("loadingOrder").asInt(-1);
                    require(vehicle != null && seen.add(id) && order > 0 && orders.add(order)
                            && row.path("vesselDeckId").asLong(row.path("deckId").asLong(-1)) == context.deckId()
                            && row.path("xMm").isNumber() && row.path("yMm").isNumber()
                            && row.path("rotationDeg").asInt(-1) == 0,
                            "INVALID_PLACEMENT", "A unique vehicle, order and valid coordinates are required.");
                    var car = new ZonePlan.Car(vehicle, row.path("xMm").asDouble()-6400,
                            row.path("yMm").asDouble(), 0, List.of());
                    var fixed = context.retained().get(id);
                    require(fixed == null || fixed.x() == car.x() && fixed.z() == car.z(),
                            "LOADED_POSITION_CHANGED", "Confirmed occupancy cannot move.");
                    assigned.put(id, car);
                    requestedOrders.put(id, order);
                }
                require(seen.equals(expected.keySet()), "INCOMPLETE_VEHICLE_SET", "Keep every eligible and confirmed vehicle.");
            }
            require(layoutValid(assigned.values()), "INVALID_FIXED_LAYOUT", "Confirmed or submitted positions conflict.");
            pending = context.vehicles().stream().filter(v -> !assigned.containsKey(v.id()))
                    .sorted(Comparator.comparingInt(StowageEngine.Vehicle::board)
                            .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::exit).reversed())
                            .thenComparing(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed())
                            .thenComparingLong(StowageEngine.Vehicle::id)).toList();
        }

        // 갑판 경계·높이·장애물·차량 간격과 각 운항 구간의 적재 중량을 검사한다.
        boolean layoutValid(java.util.Collection<ZonePlan.Car> cars) {
            for (var car : cars) {
                var v = car.v();
                if (!Double.isFinite(car.x()) || !Double.isFinite(car.z())
                        || car.left() < -5800 || car.right() > 5800 || car.lo() < 6600 || car.hi() > 49600
                        || v.height() > 4500 || v.height() > HeightZoneProfile.JOB.coveredMaxHeightMm
                        && car.hi() > HeightZoneProfile.JOB.heightBoundaryMm
                        || car.left() < 1400 && car.right() > -1400 && car.hi() > 41900) return false;
                for (var other : cars) if (car != other && LegPlanner.overlap(v, other.v())
                        && ZoneReplay.gap(car, other) < 600) return false;
            }
            for (int stop = context.order(); stop < context.fixture().visits().size(); stop++) {
                final int at = stop;
                var present = cars.stream().filter(c -> c.v().board() <= at && c.v().exit() > at).toList();
                if (present.stream().mapToDouble(c -> c.v().kg()).sum() > context.capacity()
                        || !LoadingGroupPolicy.DEFAULT.allows(present.stream().map(ZonePlan.Car::v).toList())) return false;
            }
            return true;
        }

        // 고정 차량은 건드리지 않고 나머지 차량의 위치를 제한 시간·탐색 횟수 안에서 찾는다.
        boolean search(int index) {
            if (++attempts > 2500 || System.nanoTime() > deadline || Thread.currentThread().isInterrupted()) return false;
            if (index == pending.size()) { proof = replay(); return proof != null; }
            var vehicle = pending.get(index);
            var positions = new ArrayList<>(LegPlanner.choices(context.grid(), vehicle,
                    new ArrayList<>(assigned.values()), null, 28100));
            positions.sort(Comparator.comparingDouble(c -> Math.abs(c.x()*vehicle.kg()) + Math.abs((c.z()-28100)*vehicle.kg())));
            for (var car : positions) {
                assigned.put(vehicle.id(), car);
                if (layoutValid(assigned.values()) && search(index+1)) return true;
                assigned.remove(vehicle.id());
                if (System.nanoTime() > deadline || attempts > 2500) break;
            }
            return false;
        }

        // 현재 기항지부터 마지막 기항지까지 하선 후 승선 순서로 실제 이동 가능 경로를 다시 검증한다.
        List<FreeSpaceAccess.Proof> replay() {
            var active = new ArrayList<>(context.retained().values());
            var result = new ArrayList<FreeSpaceAccess.Proof>();
            var gate = FreeSpaceAccess.Gate.defaultGate();
            for (int stop = context.order(); stop < context.fixture().visits().size(); stop++) {
                final int at = stop;
                if (!moveBatch(active.stream().filter(c -> c.v().exit() == at).toList(), false, at, active, result, gate)) return null;
                var incoming = assigned.values().stream().filter(c -> c.v().board() == at
                        && !context.retained().containsKey(c.v().id())).toList();
                if (!moveBatch(incoming, true, at, active, result, gate)) return null;
            }
            return active.isEmpty() ? result : null;
        }

        // 선적·하선 차량이 현재 점유 차량을 피해서 램프를 통과할 수 있는지 확인하고 작업 순서를 만든다.
        boolean moveBatch(List<ZonePlan.Car> cars, boolean entering, int stop, List<ZonePlan.Car> active,
                          List<FreeSpaceAccess.Proof> result, FreeSpaceAccess.Gate gate) {
            var remaining = new ArrayList<>(cars);
            remaining.sort(entering
                    ? Comparator.comparingDouble(ZonePlan.Car::z).reversed().thenComparingLong(c -> c.v().id())
                    : Comparator.comparingDouble(ZonePlan.Car::z).thenComparingLong(c -> c.v().id()));
            if (entering && stop == context.order() && !requestedOrders.isEmpty())
                remaining.sort(Comparator.comparingInt(c -> requestedOrders.get(c.v().id())));
            while (!remaining.isEmpty()) {
                boolean moved = false;
                for (var car : new ArrayList<>(remaining)) {
                    if (System.nanoTime() > deadline) return false;
                    var path = FreeSpaceAccess.plan(stop, result.size(), entering, car, gate, active, 500, 1500).proof();
                    if (path == null) {
                        if (entering && stop == context.order() && !requestedOrders.isEmpty()) return false;
                        continue;
                    }
                    FreeSpaceVerifier.verify(path, stop, result.size(), entering, car, gate, active);
                    result.add(path);
                    if (entering) active.add(car); else active.remove(car);
                    remaining.remove(car); moved = true; break;
                }
                if (!moved) return false;
            }
            return true;
        }
    }

    // 노쇼를 제외한 나머지 항로를 다시 계산한다. 고정 좌표와 이후 승하선 동선을 통과한 결과만 반환한다.
    private JsonNode suffixRequest(String operation, JsonNode input, Context context) {
        boolean recommendation = operation.equals("recommend");
        var search = new SuffixSearch(context, recommendation ? null : input.path("plan").path("placements"));
        boolean valid = search.search(0);
        if (!recommendation) return json.createObjectNode().put("valid", valid).put("safe", valid)
                .put("algorithmVersion", "V7.4_INCREMENTAL")
                .put("validationScope", "FIXED_OCCUPANCY_AND_REMAINING_VISITS");
        require(valid, "NO_VALID_SUFFIX_PLAN_FOUND", "고정 차량을 보존하는 승하선 계획을 제한된 탐색에서 찾지 못했습니다.");
        var response = json.createObjectNode();
        var candidate = response.putArray("candidates").addObject();
        var rows = candidate.putArray("placements");
        var loadOrder = new LinkedHashMap<Long, Integer>();
        context.retained().keySet().stream().sorted().forEach(id -> loadOrder.put(id, loadOrder.size()+1));
        search.proof.stream().filter(p -> p.stop() == context.order() && p.entering())
                .forEach(p -> loadOrder.put(p.vehicle().v().id(), loadOrder.size()+1));
        var unloadOrder = new HashMap<Long, Integer>();
        for (var proof : search.proof) if (!proof.entering()) unloadOrder.put(proof.vehicle().v().id(), unloadOrder.size()+1);
        loadOrder.forEach((id, order) -> {
            var car = search.assigned.get(id);
            rows.addObject().put("reservationVehicleId", id).put("deckId", context.deckId())
                    .put("xMm", coordinate(car.x(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("yMm", coordinate(car.z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("rotationDeg", 0).put("isFixed", context.retained().containsKey(id))
                    .put("loadingOrder", order).put("unloadingOrder", unloadOrder.get(id));
        });
        candidate.putArray("unplacedVehicles");
        return response;
    }

    private static BigDecimal coordinate(double value, BigDecimal offset, BigDecimal maximum) {
        require(Double.isFinite(value), "INVALID_COORDINATE", "Coordinate must be finite.");
        BigDecimal result = BigDecimal.valueOf(value).add(offset);
        require(result.signum() >= 0 && result.compareTo(maximum) <= 0,
                "INVALID_COORDINATE", "Coordinate is outside the deck.");
        return result;
    }

    private static boolean sameNumber(JsonNode actual, JsonNode expected) {
        return actual.isNumber() && expected.isNumber()
                && actual.decimalValue().compareTo(expected.decimalValue()) == 0;
    }

    // 요청 종류와 현재 기항지에 따라 최초 배치 또는 고정 차량을 유지하는 재배치·검증으로 분기한다.
    public JsonNode request(String operation, JsonNode input) {
        Context prepared = prepare(input);
        if (prepared.order() > 0 || !prepared.retained().isEmpty() || prepared.mode().equals("REARRANGEMENT") || operation.equals("validate-manual")) {
            require(Set.of("recommend", "validate", "validate-manual").contains(operation), "UNSUPPORTED_OPERATION", operation);
            return suffixRequest(operation, input, prepared);
        }
        if (operation.equals("validate-manual")) {
            Context context = prepare(input);
            String failure = ManualPlacementValidation.validate(context.deckId(),
                    input.path("decks").get(0).path("maxWeightKg").asDouble(), context.vehicles(),
                    input.path("plan").path("placements"));
            ObjectNode verdict = json.createObjectNode();
            int expected = (int) context.vehicles().stream().filter(v -> v.board() == 0).count();
            boolean complete = input.path("plan").path("placements").size() == expected;
            verdict.put("safe", failure == null).put("valid", failure == null && complete)
                    .put("algorithmVersion", "V7.4")
                    .put("validationScope", "MANUAL_GEOMETRY_AND_ORDERED_PATHS");
            if (failure != null) verdict.put("reason", failure);
            else if (!complete) verdict.put("reason", "INCOMPLETE_VEHICLE_SET");
            return verdict;
        }
        require(operation.equals("recommend") || operation.equals("validate"), "UNSUPPORTED_OPERATION", operation);
        Context context = prepare(input);
        IncrementalPlanner.Candidate candidate;
        try { candidate = solve(context); }
        catch (IllegalArgumentException error) { throw rejected("ENGINE_WITNESS_FAILED", error.getMessage()); }
        var placements = json.createArrayNode();
        var unloadOrders = new HashMap<Long, Integer>();
        for (var event : candidate.proof()) if (!event.entering())
            unloadOrders.put(event.vehicle().v().id(), unloadOrders.size()+1);
        int order = 0;
        for (var event : candidate.proof()) if (event.stop() == 0 && event.entering()) {
            var car = event.vehicle();
            placements.addObject().put("reservationVehicleId", car.v().id())
                    .put("deckId", context.deckId())
                    .put("xMm", coordinate(car.x(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("yMm", coordinate(car.z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("rotationDeg", 0).put("isFixed", false)
                    .put("loadingOrder", ++order).put("unloadingOrder", unloadOrders.get(car.v().id()));
        }
        if (operation.equals("recommend")) {
            var response = json.createObjectNode();
            var generated = response.putArray("candidates").addObject();
            generated.set("placements", placements);
            generated.putArray("unplacedVehicles");
            return response;
        }
        JsonNode actual = input.path("plan").path("placements");
        boolean valid = actual.isArray() && actual.size() == placements.size();
        if (valid) {
            Map<Long,JsonNode> expected = new HashMap<>();
            placements.forEach(row -> expected.put(row.path("reservationVehicleId").asLong(), row));
            Set<Long> seen = new HashSet<>();
            for (var row : actual) {
                long id = row.path("reservationVehicleId").asLong(-1);
                JsonNode match = expected.get(id);
                valid &= seen.add(id) && match != null && row.path("vesselDeckId").asLong(row.path("deckId").asLong(-1)) == context.deckId()
                        && sameNumber(row.path("xMm"), match.path("xMm"))
                        && sameNumber(row.path("yMm"), match.path("yMm"))
                        && row.path("rotationDeg").asInt(-1) == 0
                        && row.path("loadingOrder").asInt(-1) == match.path("loadingOrder").asInt();
            }
        }
        ObjectNode verdict = json.createObjectNode();
        verdict.put("valid", valid).put("algorithmVersion", "V7.4")
                .put("validationScope", "EXACT_RECOMPUTED_CANDIDATE_ONLY");
        return verdict;
    }
}
