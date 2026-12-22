package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;

import com.project.rampway.stowage.v74.model.PlacementStrategy;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** 같은 정적 제약 아래 여러 탐색 설정을 비교하는 실험용 계획기. */
public final class AdaptiveStowagePlanner {
    public record Config(double hybridThreshold, double balanceThreshold, int maxLanePatterns) {
        public Config {
            if (!Double.isFinite(hybridThreshold) || !Double.isFinite(balanceThreshold)
                    || hybridThreshold < 0 || hybridThreshold > balanceThreshold || balanceThreshold > 1
                    || maxLanePatterns < 1) {
                throw new IllegalArgumentException("Invalid adaptive search configuration");
            }
        }
        public static Config defaults() { return new Config(0.20, 0.50, 10000); }
    }

    public record SegmentDemand(int stop, int count, double weightKg, double cargoRatio,
                                double unloadingWeightKg) {}
    public record Demand(double totalKg, double cargoRatio, double maxVehicleKg,
                         double maxVehicleRatio, List<SegmentDemand> segments,
                         PlacementStrategy preferred) {}
    public record Candidate(PlacementStrategy strategy, DynamicPlanner.Plan plan,
                            long elapsedNanos, int evaluatedPatterns, boolean limitReached) {}
    public record Outcome(DynamicPlanner.Plan plan, PlacementStrategy requested,
                          PlacementStrategy selected, Demand demand, boolean baselineUsed,
                          List<Candidate> candidates, long elapsedNanos) {}

    private final LoadingGroupPolicy policy;
    private final Config config;

    public AdaptiveStowagePlanner() { this(LoadingGroupPolicy.DEFAULT, Config.defaults()); }
    public AdaptiveStowagePlanner(LoadingGroupPolicy policy, Config config) {
        this.policy = Objects.requireNonNull(policy);
        this.config = Objects.requireNonNull(config);
    }

    /**
     * fixedSet=true이면 지정된 차량을 모두 배치할 수 없는 경우 실패한다.
     * baseline은 동일 입력과 갑판에서 독립 검증을 통과한 경우에만 후보로 사용한다.
     */
    public Outcome initial(StowageEngine.Deck deck, int stop, List<StowageEngine.Vehicle> arrivals,
                           PlacementStrategy strategy, boolean fixedSet, DynamicPlanner.Plan baseline) {
        Objects.requireNonNull(deck);
        Objects.requireNonNull(arrivals);
        Objects.requireNonNull(strategy);
        var input = List.copyOf(arrivals);
        var validator = new PlacementValidator(policy);
        if (baseline != null) {
            if (!sameDeck(deck, baseline.deck())) {
                throw new IllegalArgumentException("Baseline deck settings do not match");
            }
            // Validator checks full vehicle equality, IDs, group/weight, placement and rejection coverage.
            validator.validate(baseline, stop, List.of(), input);
            if (!baseline.result().rejected().isEmpty()) {
                throw new IllegalArgumentException("Baseline with rejected vehicles cannot prove identical input");
            }
        }
        Demand demand = analyze(input, stop, config);
        var order = new ArrayList<PlacementStrategy>();
        if (strategy == PlacementStrategy.AUTO) {
            order.add(demand.preferred());
            for (var item : List.of(PlacementStrategy.CAPACITY_FIRST, PlacementStrategy.HYBRID,
                                    PlacementStrategy.BALANCE_FIRST)) {
                if (!order.contains(item)) order.add(item);
            }
        } else {
            order.add(strategy);
        }

        long started = System.nanoTime();
        var candidates = new ArrayList<Candidate>();
        DynamicPlanner.Plan best = baseline;
        PlacementStrategy selected = null; // null denotes the supplied baseline.
        for (var item : order) {
            long candidateStart = System.nanoTime();
            var planner = new DynamicPlanner(policy, item, config.maxLanePatterns());
            var candidate = planner.initial(deck, stop, input);
            validator.validate(candidate, stop, List.of(), input);
            var stats = planner.lastSearch();
            candidates.add(new Candidate(item, candidate, System.nanoTime() - candidateStart,
                    stats.evaluatedPatterns(), stats.limitReached()));
            if (fixedSet && !candidate.result().rejected().isEmpty()) continue;
            if (best == null || PlanComparator.better(candidate, best)) {
                best = candidate;
                selected = item;
            }
        }
        if (best == null) {
            boolean limited = candidates.stream().anyMatch(Candidate::limitReached);
            var reasons = candidates.stream().map(c -> c.strategy() + ":" + c.plan().result().rejected())
                    .toList();
            throw new IllegalStateException("No complete fixed-set placement found; limitReached="
                    + limited + "; rejections=" + reasons);
        }
        return new Outcome(best, strategy, selected, demand, best == baseline && baseline != null,
                List.copyOf(candidates), System.nanoTime() - started);
    }

    /** 기존 위치와 차선은 각 엔진과 독립 검증기에서 보호한다. */
    public Outcome next(DynamicPlanner.Plan previous, int stop, List<StowageEngine.Placement> fixed,
                        List<StowageEngine.Vehicle> arrivals, PlacementStrategy strategy) {
        Objects.requireNonNull(previous);
        var input = List.copyOf(arrivals);
        var existing = List.copyOf(fixed);
        var all = new ArrayList<StowageEngine.Vehicle>();
        existing.forEach(p -> all.add(p.vehicle()));
        all.addAll(input);
        Demand demand = analyze(all, stop, config);
        var order = new ArrayList<PlacementStrategy>();
        if (strategy == PlacementStrategy.AUTO) {
            order.add(demand.preferred());
            for (var item : List.of(PlacementStrategy.CAPACITY_FIRST, PlacementStrategy.HYBRID,
                                    PlacementStrategy.BALANCE_FIRST)) if (!order.contains(item)) order.add(item);
        } else order.add(Objects.requireNonNull(strategy));
        long started = System.nanoTime();
        DynamicPlanner.Plan best = null;
        PlacementStrategy selected = null;
        var candidates = new ArrayList<Candidate>();
        var validator = new PlacementValidator(policy);
        for (var item : order) {
            long begin = System.nanoTime();
            var planner = new DynamicPlanner(policy, item, config.maxLanePatterns());
            var plan = planner.next(previous, stop, existing, input);
            validator.validate(plan, stop, existing, input);
            candidates.add(new Candidate(item, plan, System.nanoTime() - begin, 0, false));
            if (best == null || PlanComparator.better(plan, best)) { best = plan; selected = item; }
        }
        return new Outcome(best, strategy, selected, demand, false, List.copyOf(candidates),
                System.nanoTime() - started);
    }

    public static Demand analyze(List<StowageEngine.Vehicle> vehicles, int stop, Config config) {
        Objects.requireNonNull(vehicles);
        Objects.requireNonNull(config);
        double total = 0, cargo = 0, max = 0;
        var stops = new TreeSet<Integer>();
        stops.add(stop);
        for (var vehicle : vehicles) {
            total += vehicle.kg();
            if (vehicle.type().prefersCenter()) cargo += vehicle.kg();
            max = Math.max(max, vehicle.kg());
            if (vehicle.exit() > stop) stops.add(vehicle.exit());
        }
        double ratio = total == 0 ? 0 : cargo / total;
        PlacementStrategy preferred = ratio < config.hybridThreshold() ? PlacementStrategy.CAPACITY_FIRST
                : ratio < config.balanceThreshold() ? PlacementStrategy.HYBRID : PlacementStrategy.BALANCE_FIRST;
        var segments = new ArrayList<SegmentDemand>();
        for (int segment : stops) {
            double weight = 0, cargoWeight = 0, unload = 0;
            int count = 0;
            for (var vehicle : vehicles) {
                if (vehicle.exit() == segment) unload += vehicle.kg();
                if (vehicle.board() <= segment && vehicle.exit() > segment) {
                    weight += vehicle.kg(); count++;
                    if (vehicle.type().prefersCenter()) cargoWeight += vehicle.kg();
                }
            }
            if (count > 0) segments.add(new SegmentDemand(segment, count, weight,
                    weight == 0 ? 0 : cargoWeight / weight, unload));
        }
        return new Demand(total, ratio, max, total == 0 ? 0 : max / total, List.copyOf(segments), preferred);
    }

    private static boolean sameDeck(StowageEngine.Deck a, StowageEngine.Deck b) {
        // Lane pattern may differ; all physical dimensions and the weight limit must match.
        return a.width() == b.width() && a.length() == b.length() && a.height() == b.height()
                && a.maneuver() == b.maneuver() && a.gap() == b.gap() && a.wall() == b.wall()
                && Double.compare(a.maxKg(), b.maxKg()) == 0;
    }
}
