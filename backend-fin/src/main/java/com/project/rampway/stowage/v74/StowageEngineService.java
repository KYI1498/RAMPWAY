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
                           int order, String mode) {}

    private Context prepare(JsonNode input) {
        require(HeightZoneProfile.JOB == HeightZoneProfile.STERN_40,
                "PROFILE_NOT_CONFIGURED", "Start with -Drampway.height=STERN_40.");
        String mode = input.path("executionMode").asString();
        require(mode.equals("VIRTUAL") || mode.equals("FINAL"), "UNSUPPORTED_MODE", mode);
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
        require(current != null && current == 0, "UNSUPPORTED_RETAINED_STATE",
                "Later visits require a confirmed residual occupancy ledger.");
        JsonNode full = input.path("fullManifest");
        require(full.isArray() && !full.isEmpty(), "INCOMPLETE_MANIFEST", "Complete confirmed booking list required.");
        Set<Long> ids = new HashSet<>();
        List<StowageEngine.Vehicle> vehicles = new ArrayList<>();
        for (JsonNode row : full) {
            long id = integer(row, "id");
            require(id > 0 && ids.add(id), "INVALID_VEHICLE_ID", "Duplicate vehicle ID.");
            Integer board = ordinal.get(number(row, "boardingStopOrder"));
            Integer exit = ordinal.get(number(row, "alightingStopOrder"));
            require(board != null && exit != null && board < exit,
                    "INVALID_OD", "Reservation visit order is invalid.");
            String status = row.path("status").asString();
            require(!status.equals("LOADED"), "UNSUPPORTED_RETAINED_STATE",
                    "Loaded vehicles need a verified position ledger.");
            if (mode.equals("FINAL") && board == 0)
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
            JsonNode weight = mode.equals("FINAL") && board == 0 ? row.path("actualWeightKg") : row.path("weightKg");
            require(weight.isNumber() && weight.asDouble() > 0, "INVALID_WEIGHT", "Vehicle weight required.");
            vehicles.add(new StowageEngine.Vehicle(id, type, priority,
                    number(row,"lengthMm"), number(row,"widthMm"), number(row,"heightMm"),
                    weight.asDouble(), board, exit));
        }
        var stops = IntStream.range(0, visits.size()).mapToObj(i ->
                new MultiStopPlanner.Stop(i, String.valueOf(integer(visits.get(i),"id")),
                        vehicles.stream().filter(v -> v.board() == i).toList())).toList();
        var fixture = new ReservationWitness.Fixture("BACKEND", 0, "V7.4", "STERN_40",
                stops, MultiStopPlanner.State.empty());
        var grid = LegPlanner.grid(3, 4, 24000, 0);
        return new Context(integer(deck,"id"), List.copyOf(vehicles), fixture, grid, current, mode);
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

    public JsonNode request(String operation, JsonNode input) {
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
        int order = 0;
        for (var event : candidate.proof()) if (event.stop() == 0 && event.entering()) {
            var car = event.vehicle();
            placements.addObject().put("reservationVehicleId", car.v().id())
                    .put("deckId", context.deckId())
                    .put("xMm", coordinate(car.x(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("yMm", coordinate(car.z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("rotationDeg", 0).put("isFixed", false)
                    .put("loadingOrder", ++order);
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
                valid &= seen.add(id) && match != null && row.path("vesselDeckId").asLong(-1) == context.deckId()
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
