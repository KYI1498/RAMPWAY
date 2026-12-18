package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** V6.3 fixture를 그대로 사용해 전략별 결과를 기록하는 실행형 실험. */
public final class V64Tests {
    private static PrintWriter results;
    private static PrintWriter legs;
    private static int checks;
    private static int scenarioRows;

    private static void check(boolean condition, String message) {
        checks++;
        if (!condition) throw new AssertionError(message);
    }

    private static String quote(Object value) {
        return "\"" + String.valueOf(value).replace("\"", "\"\"") + "\"";
    }

    private static String ids(List<StowageEngine.Placement> placements) {
        return placements.stream().map(p -> p.vehicle().id()).sorted()
                .map(String::valueOf).collect(Collectors.joining("|"));
    }

    private static String rejectionIds(StowageEngine.Result result) {
        return result.rejected().stream().map(r -> r.id() + ":" + r.reason())
                .collect(Collectors.joining("|"));
    }

    private static double cargoRatio(List<StowageEngine.Vehicle> vehicles) {
        double weight = vehicles.stream().mapToDouble(StowageEngine.Vehicle::kg).sum();
        double cargo = vehicles.stream().filter(v -> v.type().prefersCenter())
                .mapToDouble(StowageEngine.Vehicle::kg).sum();
        return weight == 0 ? 0 : cargo / weight;
    }

    private static void record(String scenario, int profile, double ratio,
                               PlacementStrategy requested, PlacementStrategy selected,
                               AdaptiveStowagePlanner.Demand demand, List<StowageEngine.Vehicle> input,
                               DynamicPlanner.Plan plan, boolean baselineUsed, long nanos,
                               int patterns, boolean limited, int stop,
                               List<StowageEngine.Placement> fixed) {
        new PlacementValidator().validate(plan, stop, fixed, input);
        var placements = plan.result().placements();
        var deck = plan.deck();
        var metrics = BalanceEvaluator.evaluate(plan);
        var placedVehicles = placements.stream().map(StowageEngine.Placement::vehicle).toList();
        double area = placements.stream().mapToDouble(p -> (double) p.vehicle().length() * p.vehicle().width()).sum();
        double denominator = (double) deck.width() * (deck.length() - deck.maneuver());
        double maxMx = 0, maxMz = 0;
        var stops = new TreeSet<Integer>();
        stops.add(stop);
        for (var placement : placements) stops.add(placement.vehicle().exit());
        double worst = 0, sum = 0;
        int count = 0;
        int previous = stop;
        for (int current : stops) {
            var active = placements.stream().filter(p -> p.vehicle().exit() > current).toList();
            if (active.isEmpty()) continue;
            double weight = active.stream().mapToDouble(p -> p.vehicle().kg()).sum();
            double mx = active.stream().mapToDouble(StowageEngine::moment).sum();
            double mz = active.stream().mapToDouble(p -> p.vehicle().kg()
                    * (p.z() - BalancePolicy.targetZ(deck)) / 1000.0).sum();
            double dx = mx * 1000 / weight;
            double dz = mz * 1000 / weight;
            double ex = dx / (deck.width() / 2.0);
            double ez = dz / ((deck.length() - deck.maneuver()) / 2.0);
            double score = Math.hypot(ex, ez);
            maxMx = Math.max(maxMx, Math.abs(mx)); maxMz = Math.max(maxMz, Math.abs(mz));
            worst = Math.max(worst, score); sum += score; count++;
            final int last = previous;
            String unloaded = placements.stream().filter(p -> p.vehicle().exit() > last && p.vehicle().exit() <= current)
                    .map(p -> Long.toString(p.vehicle().id())).sorted().collect(Collectors.joining("|"));
            String loaded = current == stop ? input.stream().filter(v -> placements.stream()
                    .anyMatch(p -> p.vehicle().id() == v.id())).map(v -> Long.toString(v.id()))
                    .sorted().collect(Collectors.joining("|")) : "";
            legs.printf(Locale.ROOT, "%s,%s,%.2f,%s,%d,N/A,%s,%d,%s,%s,%.3f,%.6f,%.6f,%.6f,%.6f,%.9f,%.9f,%.9f,%.3f,%.3f%n",
                    scenario, V63Tests.profile(profile), ratio, requested, current, quote(ids(active)), active.size(),
                    quote(unloaded), quote(loaded), weight, dx, BalancePolicy.targetZ(deck) + dz,
                    dx, dz, ex, ez, score, mx, mz);
            previous = current;
        }
        check(Math.abs(metrics.voyageBalanceScore() - worst) < 1e-10, scenario + " max formula");
        check(Math.abs(metrics.meanBalanceScore() - (count == 0 ? 0 : sum / count)) < 1e-10,
                scenario + " mean formula");
        results.printf(Locale.ROOT,
                "%s,%s,%.2f,%s,%s,%s,%d,%d,%d,%s,%s,%.3f,%.8f,%.8f,%.8f,%.8f,%.3f,%.9f,%.9f,%.3f,%.3f,%.6f,%s,%s,%.3f,%d,%s,PASS%n",
                scenario, V63Tests.profile(profile), ratio, requested, selected == null ? "BASELINE" : selected,
                demand.preferred(), input.size() + fixed.size(), placements.size(), plan.result().rejected().size(),
                quote(ids(placements)), quote(rejectionIds(plan.result())), plan.result().kg(),
                plan.result().kg() / V63Tests.BUDGET, area / denominator, demand.cargoRatio(),
                cargoRatio(placedVehicles), demand.maxVehicleKg(), metrics.voyageBalanceScore(),
                metrics.meanBalanceScore(), maxMx, maxMz, metrics.heavyDistance(), quote(deck.widths()),
                baselineUsed, nanos / 1_000_000.0, patterns, limited);
        results.flush(); legs.flush(); scenarioRows++;
    }

    private static void compare(String scenario, int profile, double ratio,
                                List<StowageEngine.Vehicle> input, boolean fixedSet,
                                DynamicPlanner.Plan baseline) {
        var adaptive = new AdaptiveStowagePlanner();
        var outcome = adaptive.initial(V63Tests.deck(ratio), 0, input, PlacementStrategy.AUTO, fixedSet, baseline);
        for (var candidate : outcome.candidates()) {
            var plan = candidate.plan();
            boolean used = baseline != null && !PlanComparator.better(plan, baseline);
            if (used) plan = baseline;
            record(scenario, profile, ratio, candidate.strategy(), used ? null : candidate.strategy(),
                    outcome.demand(), input, plan, used, candidate.elapsedNanos(),
                    candidate.evaluatedPatterns(), candidate.limitReached(), 0, List.of());
        }
        int totalPatterns = outcome.candidates().stream().mapToInt(AdaptiveStowagePlanner.Candidate::evaluatedPatterns).sum();
        boolean limited = outcome.candidates().stream().anyMatch(AdaptiveStowagePlanner.Candidate::limitReached);
        record(scenario, profile, ratio, PlacementStrategy.AUTO, outcome.selected(), outcome.demand(), input,
                outcome.plan(), outcome.baselineUsed(), outcome.elapsedNanos(), totalPatterns, limited, 0, List.of());
        if (fixedSet) {
            check(outcome.plan().result().placements().size() == input.size(), "fixed set count");
            if (baseline != null) check(!PlanComparator.better(baseline, outcome.plan()), "baseline regression");
        }
        if (scenario.startsWith("CAP_")) {
            int expected = scenario.contains("SMALL") ? 35 : scenario.contains("MEDIUM") ? 30 : 20;
            check(outcome.plan().result().placements().size() == expected, scenario + " capacity");
        }
        System.out.printf("PASS scenario=%s profile=%s ratio=%.2f selected=%s rows=4%n",
                scenario, V63Tests.profile(profile), ratio, outcome.selected());
        System.out.flush();
    }

    private static void fixedTests() {
        var planner = new AdaptiveStowagePlanner();
        for (int profile = 0; profile < 2; profile++) {
            var cars = V63Tests.fixed9(profile);
            var baseline = V63Tests.baseline(cars, true, .8);
            for (var strategy : PlacementStrategy.values()) {
                var output = planner.initial(V63Tests.deck(.8), 0, cars, strategy, true, baseline);
                check(!PlanComparator.better(baseline, output.plan()), "baseline protection " + strategy);
                check(output.plan().result().placements().size() == 9, "fixed count");
            }
            var changed = new ArrayList<>(cars);
            var v = changed.getFirst();
            changed.set(0, new StowageEngine.Vehicle(v.id(), v.type(), v.priority(), v.length(),
                    v.width(), v.height(), v.kg() + 1, v.board(), v.exit()));
            try {
                planner.initial(V63Tests.deck(.8), 0, changed, PlacementStrategy.HYBRID, true, baseline);
                throw new AssertionError("changed input reused baseline");
            } catch (IllegalStateException | IllegalArgumentException expected) { checks++; }
        }
        var tooHeavy = V63Tests.vehicle(8000, 7, 0, 0, 4);
        var deck = V63Tests.deck(.01);
        try {
            planner.initial(deck, 0, List.of(tooHeavy), PlacementStrategy.CAPACITY_FIRST, true, null);
            throw new AssertionError("impossible set accepted");
        } catch (IllegalStateException expected) { checks++; }
        var lowBudget = new AdaptiveStowagePlanner(LoadingGroupPolicy.DEFAULT,
                new AdaptiveStowagePlanner.Config(.2, .5, 1));
        var limited = lowBudget.initial(V63Tests.deck(1), 0, V63Tests.fixed9(0),
                PlacementStrategy.HYBRID, false, null);
        check(limited.candidates().getFirst().limitReached(), "budget not reported");
        System.out.println("PASS baseline matching, fixed set and budget");
    }

    private static StowageEngine.Vehicle weighted(long id, VehicleType type, double kg, int exit) {
        return new StowageEngine.Vehicle(id, type, PriorityType.GENERAL, 4000, 1800, 1400, kg, 0, exit);
    }

    private static void mathTests() {
        var config = AdaptiveStowagePlanner.Config.defaults();
        check(AdaptiveStowagePlanner.analyze(List.of(), 0, config).preferred() == PlacementStrategy.CAPACITY_FIRST, "empty");
        for (double ratio : new double[]{.1999, .2, .2001, .4999, .5, .5001}) {
            var set = List.of(weighted(1, VehicleType.SMALL, 10000 * (1 - ratio), 4),
                    weighted(2, VehicleType.TRUCK_1T, 10000 * ratio, 4));
            var preferred = AdaptiveStowagePlanner.analyze(set, 0, config).preferred();
            var expected = ratio < .2 ? PlacementStrategy.CAPACITY_FIRST : ratio < .5
                    ? PlacementStrategy.HYBRID : PlacementStrategy.BALANCE_FIRST;
            check(preferred == expected, "threshold " + ratio);
        }
        var deck = V63Tests.deck(1);
        var v = weighted(1, VehicleType.MEDIUM, 1000, 4);
        var p = new StowageEngine.Placement(v, 0, 3000, 22335, 1);
        var one = new DynamicPlanner.Plan(deck, new StowageEngine.Result(List.of(p), List.of(), 1000, 3000));
        check(Math.abs(BalanceEvaluator.evaluate(one).voyageBalanceScore() - 3000 / 6087.5) < 1e-12, "hand E");
        check(Math.abs(StowageEngine.moment(p) - 3000) < 1e-9, "hand moment");
        var heavy = weighted(2, VehicleType.MEDIUM, 30000, 4);
        var hp = new StowageEngine.Placement(heavy, 0, 3000, 22335, 1);
        check(Math.abs(StowageEngine.moment(hp) - 90000) < 1e-9, "heavy moment");
        var reflected = new StowageEngine.Placement(v, 0, -3000, 22335, 1);
        var mirror = new DynamicPlanner.Plan(deck, new StowageEngine.Result(List.of(reflected), List.of(), 1000, -3000));
        check(Math.abs(BalanceEvaluator.evaluate(one).voyageBalanceScore()
                - BalanceEvaluator.evaluate(mirror).voyageBalanceScore()) < 1e-12, "reflection");
        System.out.println("PASS threshold and formula checks");
    }

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]); Files.createDirectories(directory);
        results = new PrintWriter(Files.newBufferedWriter(directory.resolve("test-results.csv")));
        legs = new PrintWriter(Files.newBufferedWriter(directory.resolve("leg-results.csv")));
        results.println("scenario,profile,cap_ratio,requested_strategy,selected_strategy,preferred_strategy,input_count,placed_count,rejected_count,placed_ids,rejected_ids_and_reasons,loaded_kg,loaded_budget_ratio,floor_area_ratio,cargo_weight_ratio_input,cargo_weight_ratio_placed,max_vehicle_kg,voyage_max,voyage_mean,max_abs_mx_kgm,max_abs_mz_kgm,weighted_center_distance_m,lane_pattern,baseline_candidate_used,time_ms,explored_lane_patterns,limit_reached,validation");
        legs.println("scenario,profile,cap_ratio,strategy,stop_order,stop_id,active_ids,active_count,unloaded_ids,newly_loaded_ids,W_kg,Gx_mm,Gz_mm,Dx_mm,Dz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm");
        mathTests(); fixedTests();
        int[][] demand = {{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},
                {4,4,2,0,0,0,0,0,1},{4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},
                {1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
        for (int profile = 0; profile < 2; profile++) {
            for (double ratio : new double[]{.8, 1}) {
                compare("MIXED15", profile, ratio, V63Tests.mixed(profile), false, null);
                for (int i = 0; i < demand.length; i++)
                    compare("DEMAND_" + i, profile, ratio, V63Tests.repeat(demand[i], profile, false), false, null);
                for (int type = 0; type < 3; type++) for (int extra = 0; extra <= 1; extra++) {
                    int[] counts = new int[15]; counts[type] = new int[]{35, 30, 20}[type] + extra;
                    compare("CAP_" + VehicleType.values()[type] + "_" + counts[type], profile, ratio,
                            V63Tests.repeat(counts, profile, true), false, null);
                }
                var fixed = V63Tests.fixed9(profile);
                compare("FIXED_SEARCH", profile, ratio, fixed, true, null);
                compare("FIXED_BASELINE", profile, ratio, fixed, true, V63Tests.baseline(fixed, true, ratio));
            }
        }
        results.close(); legs.close();
        System.out.printf("TOTAL scenario_rows=%d assertion_checks=%d%n", scenarioRows, checks);
    }
}
