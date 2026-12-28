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
    private static final System.Logger LOGGER=System.getLogger(StowageEngineService.class.getName());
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

    record Context(long deckId, List<StowageEngine.Vehicle> vehicles,
                           ReservationWitness.Fixture fixture, ZonePlan.Grid grid,
                           int order, String mode) {}

    Context prepare(JsonNode input) {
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
        require(current != null && (mode.equals("VIRTUAL") || current == 0), "UNSUPPORTED_RETAINED_STATE",
                "Later visits require a confirmed residual occupancy ledger.");
        JsonNode full = input.path("fullManifest");
        require(full.isArray() && !full.isEmpty(), "INCOMPLETE_MANIFEST", "Complete confirmed booking list required.");
        Set<Long> ids = new HashSet<>();
        Set<Long> currentEligible = new HashSet<>();
        for (var row : input.path("vehicles")) currentEligible.add(integer(row, "id"));
        List<StowageEngine.Vehicle> vehicles = new ArrayList<>();
        for (JsonNode row : full) {
            long id = integer(row, "id");
            require(id > 0 && ids.add(id), "INVALID_VEHICLE_ID", "Duplicate vehicle ID.");
            Integer board = ordinal.get(number(row, "boardingStopOrder"));
            Integer exit = ordinal.get(number(row, "alightingStopOrder"));
            require(board != null && exit != null && board < exit,
                    "INVALID_OD", "Reservation visit order is invalid.");
            if (mode.equals("FINAL") && board == current && !currentEligible.contains(id)) continue;
            String status = row.path("status").asString();
            require(!status.equals("LOADED"), "UNSUPPORTED_RETAINED_STATE",
                    "Loaded vehicles need a verified position ledger.");
            if (mode.equals("FINAL") && board == 0
                    && (!status.equals("CHECKED_IN") || !row.path("actualWeightKg").isNumber()
                        || row.path("yardState").asString().equals("TEMP_EXIT"))) {
                String reason = !status.equals("CHECKED_IN") ? "CHECK_IN_REQUIRED"
                        : row.path("yardState").asString().equals("TEMP_EXIT") ? "VEHICLE_OFF_SITE" : "WEIGHT_REQUIRED";
                throw new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, "MEASUREMENT_REQUIRED",
                        "Current vehicles need completed check-in and weighing.", Map.of("vehicleDiagnostics",
                        List.of(Map.of("reservationVehicleId", id, "reasonCode", reason))));
            }
            JsonNode kinds = contract.path("vehicleTypes");
            JsonNode modelId = row.path("vehicleModelId");
            String model = modelId.isString() ? modelId.asString()
                    : modelId.isIntegralNumber() ? modelId.toString() : "";
            String kind = kinds.path(model).asString("");
            VehicleType type;
            try { type = VehicleType.valueOf(kind); }
            catch (IllegalArgumentException error) {
                throw rejected("UNMAPPED_VEHICLE_TYPE", "Vehicle model needs an explicit V7.4 type: vehicleModelId="
                        + model + ", reservationVehicleId=" + id + ".");
            }
            PriorityType priority = switch (row.path("allocatedSpacePool").asString()) {
                case "WHITELIST" -> PriorityType.WHITELIST;
                case "ISLAND_RESIDENT" -> PriorityType.RESIDENT;
                case "GENERAL" -> PriorityType.GENERAL;
                default -> throw rejected("UNMAPPED_PRIORITY", "Unknown allocation pool.");
            };
            JsonNode weight = mode.equals("FINAL") && board == 0 ? row.path("actualWeightKg") : row.path("weightKg");
            if (!weight.isNumber() || weight.asDouble() <= 0) {
                throw new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_WEIGHT",
                        "Vehicle weight required.", Map.of("vehicleDiagnostics", List.of(
                        Map.of("reservationVehicleId", id, "reasonCode", "WEIGHT_REQUIRED"))));
            }
            vehicles.add(new StowageEngine.Vehicle(id, type, priority,
                    number(row,"lengthMm"), number(row,"widthMm"), number(row,"heightMm"),
                    weight.asDouble(), board, exit));
        }
        var limits = new ArrayList<Map<String, Object>>();
        double maxWeight = deck.path("maxWeightKg").asDouble(Double.POSITIVE_INFINITY);
        for (var vehicle : vehicles) {
            if (vehicle.height() > HeightZoneProfile.JOB.openMaxHeightMm) {
                limits.add(Map.of("reservationVehicleId", vehicle.id(), "reasonCode", "HEIGHT_LIMIT",
                        "heightMm", vehicle.height(), "limitMm", HeightZoneProfile.JOB.openMaxHeightMm));
            }
            if (vehicle.kg() > maxWeight) {
                limits.add(Map.of("reservationVehicleId", vehicle.id(), "reasonCode", "WEIGHT_LIMIT",
                        "weightKg", vehicle.kg(), "limitKg", maxWeight));
            }
        }
        if (!limits.isEmpty()) throw new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT,
                "VEHICLE_LIMIT_EXCEEDED", "차량이 갑판 높이 또는 중량 한도를 초과합니다.",
                Map.of("vehicleDiagnostics", limits));
        var stops = IntStream.range(0, visits.size()).mapToObj(i ->
                new MultiStopPlanner.Stop(i, String.valueOf(integer(visits.get(i),"id")),
                        vehicles.stream().filter(v -> v.board() == i).toList())).toList();
        var fixture = new ReservationWitness.Fixture("BACKEND", 0, "V7.4", "STERN_40",
                stops, MultiStopPlanner.State.empty());
        var grid = LegPlanner.gridForVehicles(vehicles);
        return new Context(integer(deck,"id"), List.copyOf(vehicles), fixture, grid, current, mode);
    }

    private IncrementalPlanner.Candidate solve(Context context) {
        var choices = new HashMap<Long,List<ZonePlan.Car>>();
        for (var vehicle : context.vehicles())
            choices.put(vehicle.id(), LegPlanner.choices(context.grid(), vehicle, List.of(), null, 28100));
        var sorted = context.vehicles().stream()
                .sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
        var seed = PartialPlacementSearch.searchWithGapCandidates(context.fixture(), context.grid(), sorted,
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
        if (candidate == null) {
            var noPoseIds = context.vehicles().stream()
                    .filter(vehicle -> choices.getOrDefault(vehicle.id(), List.of()).isEmpty())
                    .map(StowageEngine.Vehicle::id)
                    .toList();
            var failureCategory = searchFailureCategory(seed, root, noPoseIds);
            var rootStatus = "failureCategory=" + failureCategory + ", phase=" + root.searchPhase() + ", trials=" + root.trials()
                    + ", expanded=" + root.expanded() + ", checked=" + root.checked()
                    + ", failedVehicleCounts=" + RootLayoutSearch.summarizeFailedVehicles(root.trialDiagnostics())
                    + ", trialSummary=" + RootLayoutSearch.summarizeTrials(root.trialDiagnostics());
            var detail = "현재 탐색에서 해를 찾지 못함"
                    + "; failureCategory=" + failureCategory
                    + "; partial=" + seed.status()
                    + "(expanded=" + seed.expanded() + ", staticPruned=" + seed.staticPruned()
                    + ", complete=" + seed.complete() + ", checked=" + seed.checked()
                    + ", failedVehicleId=" + seed.failureVehicleId() + ", failureReason=" + seed.failureReason()
                    + ", failureBeamSize=" + seed.failureBeamSize()
                    + ", failureBeamDiversity=" + seed.failureBeamDiversity()
                    + ", backtrackExpanded=" + seed.backtrackExpanded()
                    + ", backtrackStatus=" + seed.backtrackStatus()
                    + ", reallocatedVehicleIds=" + seed.reallocatedVehicleIds()
                    + ", lastVehicleEntered=" + seed.lastVehicleEntered()
                    + ", comparablePeakCenterScoreBefore=" + seed.beforePeakCenterScore()
                    + ", comparablePeakCenterScoreAfter=" + seed.afterPeakCenterScore()
                    + ", failureCandidateCount=" + seed.failureCandidateCount()
                    + ", failureCandidates=" + seed.failureCandidates()
                    + ", invalidPosePruned=" + seed.invalidPosePruned()
                    + ", collisionPruned=" + seed.collisionPruned()
                    + ", groupOrWeightPruned=" + seed.groupOrWeightPruned() + ")"
                    + "; root=" + rootStatus
                    + (noPoseIds.isEmpty() ? "" : "; noStaticPoseVehicleIds=" + noPoseIds);
            var vehicleDiagnostics = new ArrayList<Map<String, Object>>();
            for (long id : noPoseIds) {
                vehicleDiagnostics.add(Map.of("reservationVehicleId", id, "reasonCode", "NO_STATIC_POSE"));
            }
            // 탐색 중 관측한 차량은 물리적 불가능으로 단정하지 않는다.
            if (seed.failureVehicleId() != null && seed.failureVehicleId().matches("[0-9]+")
                    && seed.failureReason() != null && !seed.failureReason().isBlank()) {
                long id = Long.parseLong(seed.failureVehicleId());
                if (!noPoseIds.contains(id)) vehicleDiagnostics.add(Map.of(
                        "reservationVehicleId", id, "reasonCode", "SEARCH_DIAGNOSTIC",
                        "detail", seed.failureReason()));
            }
            throw new AdminRequestException(HttpStatus.UNPROCESSABLE_CONTENT, "NO_VALID_PLAN_FOUND", detail,
                    Map.of("category", failureCategory, "vehicleDiagnostics", vehicleDiagnostics));
        }
        return candidate;
    }

    /** Bounded-search failure is never reported as proof of physical infeasibility. */
    private static String searchFailureCategory(PartialPlacementSearch.Result partial,
                                                RootLayoutSearch.Result root,
                                                List<Long> noStaticPoseVehicleIds) {
        String phase = root.searchPhase();
        if (phase.contains("TIME_LIMIT") || "TIME_LIMIT".equals(partial.backtrackStatus()))
            return "SEARCH_TIMEOUT";
        if (root.searchPhase().contains("MAXRECTS_UNLOAD_PATH_REPLAY_FAILED")
                || root.checked() > 0
                || root.trialDiagnostics().stream().anyMatch(d -> d.stopReason().startsWith("PATH_REPLAY_")))
            return "UNLOAD_PATH_REPLAY_FAILED";
        if (phase.contains("CANDIDATE_LIMIT") || phase.contains("EXPANSION_LIMIT")
                || "SEARCH_BUDGET_EXHAUSTED".equals(partial.status()))
            return "SEARCH_CANDIDATE_LIMIT";
        if (!noStaticPoseVehicleIds.isEmpty()) return "SAFETY_GEOMETRY_REJECTED";
        if (String.valueOf(partial.failureReason()).contains("GROUP_OR_WEIGHT_LIMIT"))
            return "SAFETY_GROUP_OR_WEIGHT_REJECTED";
        return "FEASIBILITY_NOT_PROVEN";
    }

    private static BigDecimal coordinate(double value, BigDecimal offset, BigDecimal maximum) {
        require(Double.isFinite(value), "INVALID_COORDINATE", "Coordinate must be finite.");
        BigDecimal result = BigDecimal.valueOf(value).add(offset);
        require(result.signum() >= 0 && result.compareTo(maximum) <= 0,
                "INVALID_COORDINATE", "Coordinate is outside the deck.");
        return result;
    }

    private static BigDecimal pathCoordinate(double value, BigDecimal offset) {
        require(Double.isFinite(value), "INVALID_COORDINATE", "Path coordinate must be finite.");
        return BigDecimal.valueOf(value).add(offset);
    }

    private static boolean sameNumber(JsonNode actual, JsonNode expected) {
        return actual.isNumber() && expected.isNumber()
                && actual.decimalValue().compareTo(expected.decimalValue()) == 0;
    }

    // 후속 기항지는 현재 출항의 확정 잔류 위치를 기준으로 신규 차량만 탐색한다.
    private JsonNode retainedRequest(String operation, JsonNode input) {
        require(input.path("executionMode").asString().equals("FINAL"),
                "UNSUPPORTED_MODE", "Retained planning requires FINAL mode.");
        var decks = input.path("decks");
        require(decks.isArray() && decks.size() == 1, "DECK_PROFILE_UNVERIFIED", "One certified deck required.");
        var deck = decks.get(0);
        var contract = deck.path("layoutData").path("v74");
        require(number(deck,"lengthMm") == 50200 && number(deck,"widthMm") == 12800
                && contract.path("profileId").asString().equals("STERN_40")
                && contract.path("geometryFingerprint").asString().equals(HeightZoneProfile.STERN_40.geometryFingerprint)
                && contract.path("coordinateContract").asString().equals("X_FROM_PORT_6400_Y_FROM_BOW")
                && HeightZoneProfile.JOB == HeightZoneProfile.STERN_40,
                "DECK_PROFILE_UNVERIFIED", "STERN_40 geometry contract required.");
        var orders = new ArrayList<Integer>();
        for (var visit : input.path("route")) orders.add(number(visit,"stopOrder"));
        java.util.Collections.sort(orders);
        int current = orders.indexOf(number(input,"currentStopOrder"));
        require(current >= 0 && new HashSet<>(orders).size() == orders.size(), "INVALID_ROUTE", "Invalid visit order.");
        var vehicles = new ArrayList<StowageEngine.Vehicle>();
        var seen = new HashSet<Long>();
        for (var row : input.path("vehicles")) {
            long id = integer(row,"id");
            require(id > 0 && seen.add(id), "INVALID_VEHICLE_ID", "Duplicate vehicle ID.");
            boolean loaded = row.path("status").asString().equals("LOADED");
            boolean fixed = !input.path("retainedPositions").path(Long.toString(id)).isMissingNode();
            require(loaded == fixed, "LOADED_POSITION_UNVERIFIED", "A confirmed position is required for each loaded vehicle.");
            int board = orders.indexOf(number(row,"boardingStopOrder"));
            int exit = orders.indexOf(number(row,"alightingStopOrder"));
            require(board >= 0 && exit > board && (loaded || board == current && exit > current),
                    "INVALID_OD", "Invalid current departure vehicle.");
            require(loaded || row.path("status").asString().equals("CHECKED_IN")
                    && !row.path("yardState").asString().equals("TEMP_EXIT"),
                    "MEASUREMENT_REQUIRED", "Current vehicles require check-in.");
            var weight = row.path("actualWeightKg");
            require(weight.isNumber() && weight.asDouble() > 0, "INVALID_WEIGHT", "Measured weight required.");
            String model = row.path("vehicleModelId").isIntegralNumber()
                    ? row.path("vehicleModelId").toString() : row.path("vehicleModelId").asString("");
            VehicleType type;
            try { type = VehicleType.valueOf(contract.path("vehicleTypes").path(model).asString("")); }
            catch (IllegalArgumentException ex) { throw rejected("UNMAPPED_VEHICLE_TYPE", "Explicit V7.4 type required."); }
            PriorityType priority = switch (row.path("allocatedSpacePool").asString()) {
                case "WHITELIST" -> PriorityType.WHITELIST;
                case "ISLAND_RESIDENT" -> PriorityType.RESIDENT;
                case "GENERAL" -> PriorityType.GENERAL;
                default -> throw rejected("UNMAPPED_PRIORITY", "Unknown allocation pool.");
            };
            vehicles.add(new StowageEngine.Vehicle(id,type,priority,number(row,"lengthMm"),
                    number(row,"widthMm"),number(row,"heightMm"),weight.asDouble(),current,Math.max(current+1,exit)));
        }
        var planner = new RetainedPlacementPlanner(integer(deck,"id"),current,
                deck.path("maxWeightKg").asDouble(),vehicles,input,json);
        if (operation.equals("diagnose")) {
            var original = planner.solveWithOriginalOrderForComparison();
            var originalSummary = planner.searchSummary();
            var revised = new RetainedPlacementPlanner(integer(deck,"id"),current,
                    deck.path("maxWeightKg").asDouble(),vehicles,input,json);
            var solution = revised.solve();
            var result = json.createObjectNode();
            result.put("scope", "RETAINED");
            result.put("legacyValid", original != null && planner.validate(planner.placements(original)) == null);
            result.put("legacySearch", originalSummary);
            boolean valid=solution != null && revised.validate(revised.placements(solution)) == null;
            result.put("revisedValid", valid);
            if(valid) try {
                result.set("passageSteps",json.readTree(json.writeValueAsString(revised.passageSteps(solution))));
            } catch (RuntimeException ex) { result.put("passageTraceStatus","TRACE_UNAVAILABLE"); }
            result.put("revisedSearch", revised.searchSummary());
            return result;
        }
        if (operation.equals("recommend")) {
            var solution = planner.solve();
            require(solution != null, "NO_VALID_PLAN_FOUND", planner.failureReason());
            LOGGER.log(System.Logger.Level.INFO,"V7.4 retained search: {0}",planner.searchSummary());
            var rows = planner.placements(solution);
            require(planner.validate(rows) == null, "ENGINE_WITNESS_FAILED", "Retained plan failed validation.");
            var response = json.createObjectNode();
            var candidate = response.putArray("candidates").addObject();
            candidate.set("placements", rows);
            candidate.putArray("unplacedVehicles");
            candidate.set("routeProof", unverifiedRampProof("RETAINED_GEOMETRIC_PATH"));
            return response;
        }
        var trace = new ArrayList<FreeSpaceAccess.Proof>();
        String failure = planner.validate(input.path("plan").path("placements"), trace);
        var verdict = json.createObjectNode().put("valid", failure == null).put("safe", failure == null)
                .put("algorithmVersion", "V7.4").put("validationScope", "RETAINED_AND_ORDERED_PATHS")
                .put("virtualPathStatus", failure == null ? "VERIFIED" : "UNVERIFIED");
        if (failure != null) verdict.put("reason", failure);
        verdict.set("routeProof", failure == null
                ? validatedRouteProof(input, trace, "RETAINED_GEOMETRIC_PATH")
                : unverifiedRampProof("RETAINED_GEOMETRIC_PATH"));
        verdict.put("physicalRampStatus", "UNVERIFIED").put("animationEligible", false);
        if (failure == null) verdict.put("physicalValidationReason", "PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE");
        return verdict;
    }

    private JsonNode partialSummary(PartialPlacementSearch.Result result,
                                    PartialPlacementSearch.BacktrackMetrics metrics) {
        var summary=json.createObjectNode();
        summary.put("status",result.status()).put("expanded",result.expanded())
                .put("backtrackExpanded",result.backtrackExpanded()).put("backtrackStatus",result.backtrackStatus())
                .put("backtrackLimitReason",metrics.limitReason())
                .put("failureVehicleId",result.failureVehicleId()).put("failureReason",result.failureReason())
                .put("centerBefore",result.beforePeakCenterScore()).put("centerAfter",result.afterPeakCenterScore())
                .put("validated",result.schedule()!=null && result.replay()!=null
                        && result.replay().status().equals("VALID_PLAN"));
        var depths=summary.putArray("backtrackByDepth");
        for(var row:metrics.snapshot()) depths.addObject().put("depth",row.depth())
                .put("vehicleId",row.vehicleId()).put("expansions",row.expansions())
                .put("rejected",row.rejected()).put("deadEnds",row.deadEnds());
        return summary;
    }
    private JsonNode rootSummary(RootLayoutSearch.Result result) {
        var summary=json.createObjectNode().put("validated",result.schedule()!=null && result.proof()!=null)
                .put("trials",result.trials()).put("expanded",result.expanded()).put("checked",result.checked());
        var failures=summary.putObject("failedVehicleCounts");
        RootLayoutSearch.summarizeFailedVehicles(result.trialDiagnostics())
                .forEach((id,count)->failures.put(id.toString(),count));
        if(result.schedule()==null) summary.put("centerAfter","N/A");
        else summary.put("centerAfter",ZonePlan.value(result.schedule()).score().peak());
        return summary;
    }
    /** Runs both searches in memory. No plan, job, or approval is written. */
    public JsonNode diagnose(JsonNode input) {
        if (input.path("executionMode").asString().equals("FINAL")
                && (!input.path("retainedPositions").isEmpty()
                    || input.path("route").size()>0 && input.path("currentStopOrder").asInt()
                       !=input.path("route").get(0).path("stopOrder").asInt()))
            return retainedRequest("diagnose",input);
        var context=prepare(input);
        var choices=new HashMap<Long,List<ZonePlan.Car>>();
        for(var vehicle:context.vehicles())
            choices.put(vehicle.id(),LegPlanner.choices(context.grid(),vehicle,List.of(),null,28100));
        var order=context.vehicles().stream()
                .sorted(Comparator.comparingDouble(StowageEngine.Vehicle::kg).reversed()).toList();
        var legacyMetrics=new PartialPlacementSearch.BacktrackMetrics();
        var revisedMetrics=new PartialPlacementSearch.BacktrackMetrics();
        var legacy=PartialPlacementSearch.measuredSearch(context.fixture(),context.grid(),order,choices,legacyMetrics,false);
        var revised=PartialPlacementSearch.measuredSearch(context.fixture(),context.grid(),order,choices,revisedMetrics,true);
        var rootLegacy=RootLayoutSearch.searchLegacyMultiStart(context.fixture(),context.grid(),context.vehicles());
        var rootRevised=RootLayoutSearch.searchMultiStart(context.fixture(),context.grid(),context.vehicles());
        var result=json.createObjectNode().put("scope","ROOT");
        result.set("legacyPartial",partialSummary(legacy,legacyMetrics));
        result.set("revisedPartial",partialSummary(revised,revisedMetrics));
        result.set("legacyRoot",rootSummary(rootLegacy));
        result.set("revisedRoot",rootSummary(rootRevised));
        return result;
    }

    public JsonNode request(String operation, JsonNode input) {
        if (input.path("executionMode").asString().equals("FINAL")
                && (!input.path("retainedPositions").isEmpty()
                    || input.path("route").size() > 0 && input.path("currentStopOrder").asInt()
                       != input.path("route").get(0).path("stopOrder").asInt())) {
            require(Set.of("recommend", "validate", "validate-manual").contains(operation),
                    "UNSUPPORTED_OPERATION", operation);
            return retainedRequest(operation, input);
        }
        // Validate the saved coordinates for both automatic and manual plans.
        if (operation.equals("validate") || operation.equals("validate-manual")) {
            Context context = prepare(input);
            var trace = new ArrayList<FreeSpaceAccess.Proof>();
            String failure = ManualPlacementValidation.validate(context.deckId(),
                    input.path("decks").get(0).path("maxWeightKg").asDouble(), context.vehicles(),
                    input.path("plan").path("placements"), trace);
            ObjectNode verdict = json.createObjectNode();
            int expected = (int) context.vehicles().stream().filter(v -> v.board() == 0).count();
            boolean complete = input.path("plan").path("placements").size() == expected;
            verdict.put("safe", failure == null).put("valid", failure == null && complete)
                    .put("algorithmVersion", "V7.4")
                    .put("validationScope", "SAVED_GEOMETRY_AND_ORDERED_PATHS");
            if (failure != null) verdict.put("reason", failure);
            else if (!complete) verdict.put("reason", "INCOMPLETE_VEHICLE_SET");
            verdict.put("virtualPathStatus", failure == null && complete ? "VERIFIED" : "UNVERIFIED");
            verdict.set("routeProof", failure == null && complete
                    ? validatedRouteProof(input, trace, "VIRTUAL_DECK_GATE_ONLY")
                    : unverifiedRampProof("VIRTUAL_DECK_GATE_ONLY"));
            verdict.put("physicalRampStatus", "UNVERIFIED").put("animationEligible", false);
            verdict.put("safe", false);
            if (failure == null && complete) verdict.put("physicalValidationReason", "PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE");
            return verdict;
        }
        require(operation.equals("recommend") || operation.equals("validate"), "UNSUPPORTED_OPERATION", operation);
        Context context = prepare(input);
        IncrementalPlanner.Candidate candidate;
        try { candidate = solve(context); }
        catch (AdminRequestException error) {
            if (operation.equals("validate") && error.code().equals("NO_VALID_PLAN_FOUND")) {
                return json.createObjectNode().put("valid", false).put("safe", false)
                        .put("reason", error.code()).put("algorithmVersion", "V7.4");
            }
            throw error;
        }
        catch (IllegalArgumentException error) { throw rejected("ENGINE_WITNESS_FAILED", error.getMessage()); }
        var placements = json.createArrayNode();
        var routeProof = routeProof(context, candidate.proof());
        int order = 0;
        for (var event : candidate.proof()) if (event.stop() == context.order() && event.entering()) {
            var car = event.vehicle();
            placements.addObject().put("reservationVehicleId", car.v().id())
                    .put("deckId", context.deckId())
                    .put("xMm", coordinate(car.x(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("yMm", coordinate(car.z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("rotationDeg", 0).put("isFixed", false)
                    .put("loadingOrder", ++order)
                    .put("unloadingOrder", unloadOrder(context, candidate.proof(), car.v().id()));
        }
        if (operation.equals("recommend")) {
            var response = json.createObjectNode();
            var generated = response.putArray("candidates").addObject();
            generated.set("placements", placements);
            generated.putArray("unplacedVehicles");
            generated.set("routeProof", routeProof);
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
                        && row.path("loadingOrder").asInt(-1) == match.path("loadingOrder").asInt()
                        && row.path("unloadingOrder").asInt(-1) == match.path("unloadingOrder").asInt();
            }
        }
        ObjectNode verdict = json.createObjectNode();
        if (!valid) verdict.put("reason", "RECOMPUTED_PLAN_MISMATCH");
        verdict.put("valid", valid).put("safe", valid).put("algorithmVersion", "V7.4")
                .put("validationScope", "EXACT_RECOMPUTED_CANDIDATE_ONLY");
        verdict.set("routeProof", routeProof);
        // The signed STERN_40 contract has no physical bow-ramp dimensions. The internal
        // full-width gate remains a virtual search boundary and cannot authorize live playback.
        verdict.put("physicalRampStatus", "UNVERIFIED")
                .put("animationEligible", false)
                .put("physicalValidationReason", "PHYSICAL_RAMP_GEOMETRY_UNAVAILABLE");
        verdict.put("safe", false);
        return verdict;
    }

    private int unloadOrder(Context context, List<FreeSpaceAccess.Proof> events, long vehicleId) {
        int targetStop = -1;
        for (var event : events) {
            if (!event.entering() && event.vehicle().v().id() == vehicleId) {
                targetStop = event.stop();
                break;
            }
        }
        if (targetStop < 0) return 0;
        int order = 0;
        for (var event : events) {
            if (event.stop() == targetStop && !event.entering()) {
                order++;
                if (event.vehicle().v().id() == vehicleId) return order;
            }
        }
        return 0;
    }

    private ObjectNode routeProof(Context context, List<FreeSpaceAccess.Proof> events) {
        return routeProof(events, "VIRTUAL_DECK_GATE_ONLY", i -> i >= 0 && i < context.fixture().visits().size()
                ? Long.parseLong(context.fixture().visits().get(i).port()) : -1L, i -> i + 1);
    }

    private ObjectNode validatedRouteProof(JsonNode input, List<FreeSpaceAccess.Proof> events, String scope) {
        var stops = new ArrayList<JsonNode>();
        input.path("route").forEach(stops::add);
        stops.sort(Comparator.comparingInt(s -> s.path("stopOrder").asInt()));
        var proof = routeProof(events, scope,
                i -> i >= 0 && i < stops.size() ? stops.get(i).path("id").asLong(-1) : -1L,
                i -> i >= 0 && i < stops.size() ? stops.get(i).path("stopOrder").asInt(-1) : -1);
        proof.put("virtualPathStatus", "VERIFIED");
        proof.put("virtualPlaybackEligible", !events.isEmpty() && proof.path("events").size() == events.size());
        return proof;
    }

    private ObjectNode routeProof(List<FreeSpaceAccess.Proof> events, String scope,
                                  java.util.function.IntToLongFunction stopId,
                                  java.util.function.IntUnaryOperator stopOrder) {
        var root = json.createObjectNode();
        root.put("schemaVersion", 1)
                .put("algorithmVersion", "V7.4")
                .put("coordinateSystem", "DECK_LOCAL_X_PORT_TO_STARBOARD_Y_BOW_TO_STERN_MM")
                .put("proofScope", scope)
                .put("gateSource", "VIRTUAL_FULL_DECK_WIDTH")
                .put("physicalRampStatus", "UNVERIFIED")
                .put("animationEligible", false);
        var rows = root.putArray("events");
        Map<String, Integer> actionOrders = new HashMap<>();
        int eventSequence = 0;
        for (var event : events) {
            long visitId = stopId.applyAsLong(event.stop());
            if (visitId <= 0) continue;
            String action = event.entering() ? "BOARD" : "UNLOAD";
            String key = visitId + ":" + action;
            int actionOrder = actionOrders.merge(key, 1, Integer::sum);
            var row = rows.addObject();
            row.put("stopId", visitId)
                    .put("stopOrder", stopOrder.applyAsInt(event.stop()))
                    .put("eventSequence", ++eventSequence)
                    .put("action", action)
                    .put("actionOrder", actionOrder)
                    .put("reservationVehicleId", event.vehicle().v().id())
                    .put("xMm", coordinate(event.vehicle().x(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("yMm", coordinate(event.vehicle().z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("rotationDeg", 0)
                    .put("lengthMm", event.vehicle().v().length())
                    .put("widthMm", event.vehicle().v().width())
                    .put("heightMm", event.vehicle().v().height())
                    .put("gateMinXMm", coordinate(event.gate().minX(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("gateMaxXMm", coordinate(event.gate().maxX(), BigDecimal.valueOf(6400), BigDecimal.valueOf(12800)))
                    .put("gateYmm", coordinate(event.gate().z(), BigDecimal.ZERO, BigDecimal.valueOf(50200)))
                    .put("policy", event.policy())
                    .put("snapshotHash", event.snapshotHash())
                    .put("digest", event.digest())
                    .put("verified", true);
            var waypoints = row.putArray("waypoints");
            for (var point : event.waypoints()) {
                waypoints.addObject()
                        .put("xMm", pathCoordinate(point.x(), BigDecimal.valueOf(6400)))
                        .put("yMm", pathCoordinate(point.z(), BigDecimal.ZERO));
            }
        }
        return root;
    }

    private ObjectNode unverifiedRampProof(String scope) {
        var proof = json.createObjectNode();
        proof.put("schemaVersion", 1).put("algorithmVersion", "V7.4")
                .put("coordinateSystem", "DECK_LOCAL_X_PORT_TO_STARBOARD_Y_BOW_TO_STERN_MM")
                .put("proofScope", scope).put("gateSource", "VIRTUAL_FULL_DECK_WIDTH")
                .put("physicalRampStatus", "UNVERIFIED").put("animationEligible", false)
                .put("proofExportStatus", "UNAVAILABLE");
        proof.putArray("events");
        return proof;
    }
}
