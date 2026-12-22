package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.DeckObstacle;
import com.project.rampway.stowage.v74.geometry.HeightZone;
import com.project.rampway.stowage.v74.geometry.V671Layout;
import com.project.rampway.stowage.v74.geometry.V68Layout;
import com.project.rampway.stowage.v74.model.PlacementStrategy;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.BalanceObjective;
import com.project.rampway.stowage.v74.balance.MassWeightedBalanceEvaluator;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** 고정 구조물이 있는 갑판의 평행 차선 후보를 제한된 범위에서 탐색한다. */
public final class CasingPlanner {
    public record LayoutPlan(DynamicPlanner.Plan plan, DeckGeometry geometry) {}
    public record Outcome(LayoutPlan result, String status, int exploredCandidates,
                          boolean limitReached, long elapsedNanos, String pathValidation) {}
    private final LoadingGroupPolicy policy;
    private final int maxCandidates;
    private final double referenceWeightKg;
    private final PlacementValidator validator;

    public CasingPlanner(LoadingGroupPolicy policy, int maxCandidates, double referenceWeightKg) {
        this.policy = Objects.requireNonNull(policy);
        if (maxCandidates <= 0 || !Double.isFinite(referenceWeightKg) || referenceWeightKg <= 0)
            throw new IllegalArgumentException("Invalid search settings");
        this.maxCandidates = maxCandidates;
        this.referenceWeightKg = referenceWeightKg;
        validator = new PlacementValidator(policy);
    }

    /** 고정 집합 모드는 모든 차량의 완성 배치만 반환하며, 탐색 실패를 불가능의 증명으로 취급하지 않는다. */
    public Outcome initial(StowageEngine.Deck base, int stop, List<StowageEngine.Vehicle> input,
                           List<DeckObstacle> obstacles, PlacementStrategy strategy,
                           BalanceObjective objective, boolean fixedSet, LayoutPlan incumbent) {
        return initial(base,stop,input,obstacles,strategy,objective,fixedSet,incumbent,V68Layout.stern(base));
    }
    public Outcome initial(StowageEngine.Deck base, int stop, List<StowageEngine.Vehicle> input,
                           List<DeckObstacle> obstacles, PlacementStrategy strategy,
                           BalanceObjective objective, boolean fixedSet, LayoutPlan incumbent,
                           List<HeightZone> heightZones) {
        Objects.requireNonNull(base); Objects.requireNonNull(input); Objects.requireNonNull(obstacles);
        V671Layout.validateDeck(base);
        Objects.requireNonNull(strategy); Objects.requireNonNull(objective);
        var vehicles = List.copyOf(input);
        var fixedObstacles = List.copyOf(obstacles);
        long started = System.nanoTime();
        LayoutPlan best = null;
        if (incumbent != null) {
            if (!sameDeck(base, incumbent.plan().deck()) || !fixedObstacles.equals(incumbent.geometry().obstacles()))
                throw new IllegalArgumentException("INCOMPATIBLE_FIXED_LAYOUT");
            var currentGeometry = new DeckGeometry(incumbent.geometry().laneCenters(), fixedObstacles, heightZones);
            try { validator.validate(incumbent.plan(), stop, List.of(), vehicles, currentGeometry); }
            catch (IllegalStateException | IllegalArgumentException ex) {
                throw new IllegalArgumentException("INCOMPATIBLE_FIXED_LAYOUT", ex);
            }
            if (!incumbent.plan().result().rejected().isEmpty())
                throw new IllegalArgumentException("INCOMPATIBLE_FIXED_LAYOUT: baseline input cannot be verified");
            best = new LayoutPlan(incumbent.plan(), currentGeometry);
        }
        var patterns = patterns(base, vehicles);
        var engines = engines(strategy, vehicles, stop);
        int explored = 0;
        boolean limited = false;
        search:
        for (var widths : patterns) {
            StowageEngine.Deck deck;
            try { deck = new StowageEngine.Deck(base.width(), base.length(), base.height(), base.maneuver(),
                    base.gap(), base.wall(), base.maxKg(), widths); }
            catch (IllegalArgumentException ex) { continue; }
            for (var centers : centers(deck)) {
                var geometry = new DeckGeometry(centers, fixedObstacles, heightZones);
                geometry.validateFor(deck);
                for (var engine : engines) {
                    if (explored >= maxCandidates) { limited = true; break search; }
                    explored++;
                    var candidate = new DynamicPlanner.Plan(deck, engine.plan(deck, stop, List.of(), vehicles, geometry));
                    if (fixedSet && !candidate.result().rejected().isEmpty()) continue;
                    var wrapped = new LayoutPlan(candidate, geometry);
                    if (best == null || better(wrapped.plan(), best.plan(), objective, stop)) best = wrapped;
                }
            }
        }
        if (best == null) return new Outcome(null, limited ? "SEARCH_LIMIT" : "NOT_FOUND", explored,
                limited, System.nanoTime() - started, "STRAIGHT_LANE_ONLY");
        validator.validate(best.plan(), stop, List.of(), vehicles, best.geometry());
        return new Outcome(best, limited ? "BEST_SO_FAR" : "PASS", explored, limited, System.nanoTime() - started, "STRAIGHT_LANE_ONLY");
    }

    /** 고정 차량을 옮기지 않고 같은 차선에서 신규 차량만 탐색한다. */
    public LayoutPlan next(LayoutPlan previous, int stop, List<StowageEngine.Placement> fixed,
                           List<StowageEngine.Vehicle> arrivals, PlacementStrategy strategy) {
        return next(previous, stop, fixed, arrivals, strategy, BalanceObjective.CENTER_OFFSET);
    }

    public LayoutPlan next(LayoutPlan previous, int stop, List<StowageEngine.Placement> fixed,
                           List<StowageEngine.Vehicle> arrivals, PlacementStrategy strategy,
                           BalanceObjective objective) {
        return next(previous,stop,fixed,arrivals,strategy,objective,V68Layout.stern(previous.plan().deck()));
    }

    public LayoutPlan next(LayoutPlan previous, int stop, List<StowageEngine.Placement> fixed,
                           List<StowageEngine.Vehicle> arrivals, PlacementStrategy strategy,
                           BalanceObjective objective, List<HeightZone> heightZones) {
        Objects.requireNonNull(previous);
        Objects.requireNonNull(strategy);
        Objects.requireNonNull(objective);
        previous = new LayoutPlan(previous.plan(), new DeckGeometry(previous.geometry().laneCenters(),
                previous.geometry().obstacles(), heightZones));
        try {
            new StowageEngine(0, false, 0, policy).plan(previous.plan().deck(), stop, fixed, List.of(), previous.geometry());
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("INCOMPATIBLE_FIXED_LAYOUT", ex);
        }
        LayoutPlan best = null;
        var requested = new ArrayList<StowageEngine.Vehicle>();
        fixed.forEach(p -> requested.add(p.vehicle()));
        requested.addAll(arrivals);
        for (var engine : engines(strategy, requested, stop)) {
            var result = engine.plan(previous.plan().deck(), stop, fixed, arrivals, previous.geometry());
            var candidate = new DynamicPlanner.Plan(previous.plan().deck(), result);
            validator.validate(candidate, stop, fixed, arrivals, previous.geometry());
            if (best == null || better(candidate, best.plan(), objective, stop))
                best = new LayoutPlan(candidate, previous.geometry());
        }
        return best;
    }

    boolean better(DynamicPlanner.Plan a, DynamicPlanner.Plan b, BalanceObjective objective, int stop) {
        if (objective == BalanceObjective.CENTER_OFFSET || !sameVehicles(a, b)) return PlanComparator.better(a, b);
        var x = MassWeightedBalanceEvaluator.evaluate(a, referenceWeightKg, stop);
        var y = MassWeightedBalanceEvaluator.evaluate(b, referenceWeightKg, stop);
        int max = Double.compare(x.weightedMax(), y.weightedMax());
        if (max != 0) return max < 0;
        int mean = Double.compare(x.weightedMean(), y.weightedMean());
        if (mean != 0) return mean < 0;
        int center = Double.compare(x.centerMax(), y.centerMax());
        if (center != 0) return center < 0;
        return PlanComparator.better(a, b);
    }
    private static boolean sameVehicles(DynamicPlanner.Plan a, DynamicPlanner.Plan b) {
        var left = a.result().placements().stream().map(StowageEngine.Placement::vehicle).collect(java.util.stream.Collectors.toSet());
        var right = b.result().placements().stream().map(StowageEngine.Placement::vehicle).collect(java.util.stream.Collectors.toSet());
        return left.equals(right) && a.result().placements().size() == b.result().placements().size();
    }
    private static boolean sameDeck(StowageEngine.Deck a, StowageEngine.Deck b) {
        return a.width() == b.width() && a.length() == b.length() && a.height() == b.height()
                && a.maneuver() == b.maneuver() && a.gap() == b.gap() && a.wall() == b.wall()
                && Double.compare(a.maxKg(), b.maxKg()) == 0;
    }
    List<StowageEngine> engines(PlacementStrategy strategy, List<StowageEngine.Vehicle> vehicles, int stop) {
        var compact = new ArrayList<StowageEngine>();
        var balance = new ArrayList<StowageEngine>();
        for (double weight : new double[]{0, .5, 2}) compact.add(new StowageEngine(weight, false, 0, policy));
        for (double weight : new double[]{0, .25, 1}) {
            balance.add(new StowageEngine(weight, true, 1, policy));
            balance.add(new StowageEngine(weight, true, 3, policy));
        }
        if (strategy == PlacementStrategy.CAPACITY_FIRST) return compact;
        if (strategy == PlacementStrategy.BALANCE_FIRST) return balance;
        var result = new ArrayList<StowageEngine>();
        var preferred = AdaptiveStowagePlanner.analyze(vehicles, stop, AdaptiveStowagePlanner.Config.defaults()).preferred();
        if (strategy == PlacementStrategy.AUTO && preferred == PlacementStrategy.BALANCE_FIRST) {
            result.addAll(balance); result.addAll(compact);
        } else {
            result.addAll(compact); result.addAll(balance);
        }
        return result;
    }
    static List<List<Integer>> patterns(StowageEngine.Deck deck, List<StowageEngine.Vehicle> vehicles) {
        var widths = new TreeSet<Integer>();
        for (var v : vehicles) if (v.width() <= deck.width() - 2L * deck.wall()) widths.add(v.width());
        if (widths.isEmpty()) widths.add(1835);
        var classes = new ArrayList<>(widths);
        if (classes.size() > 8) {
            var reduced = new TreeSet<Integer>();
            for (int i = 0; i < 8; i++) reduced.add(classes.get(i * (classes.size() - 1) / 7));
            classes = new ArrayList<>(reduced);
        }
        // 여러 차종이 섞이면 넓은 차량을 수용할 수 있는 차선부터 시도한다.
        if (classes.size() > 1) java.util.Collections.reverse(classes);
        if (!classes.contains(1835) && classes.size() < 8) classes.add(1835);
        var result = new LinkedHashSet<List<Integer>>();
        result.add(deck.widths());
        // 동종 차량의 최대 차선 후보를 먼저 확인한다.
        for (int width : classes) for (int count = 5; count >= 1; count--) {
            if ((long) width * count + (count - 1L) * deck.gap() + 2L * deck.wall() <= deck.width())
                result.add(java.util.Collections.nCopies(count, width));
        }
        enumerate(deck, classes, new ArrayList<>(), result, 0);
        return List.copyOf(result);
    }
    private static void enumerate(StowageEngine.Deck deck, List<Integer> widths, List<Integer> path,
                                  LinkedHashSet<List<Integer>> result, long used) {
        if (!path.isEmpty()) result.add(List.copyOf(path));
        if (path.size() == 5) return;
        for (int width : widths) {
            long next = used + width + (path.isEmpty() ? 0 : deck.gap());
            if (next + 2L * deck.wall() <= deck.width()) {
                path.add(width); enumerate(deck, widths, path, result, next); path.removeLast();
            }
        }
    }
    /** 중심 간격과 남은 외벽 폭을 여러 방식으로 배분한다. 최소 간격은 유지한다. */
    static List<List<Double>> centers(StowageEngine.Deck deck) {
        var result = new LinkedHashSet<List<Double>>();
        for (double extra : new double[]{0, 2.5, 50, 200, 600}) {
            double[] gaps = new double[Math.max(0, deck.lanes() - 1)];
            if (gaps.length > 0) {
                if (deck.lanes() % 2 == 1) {
                    gaps[deck.lanes()/2 - 1] = extra;
                    gaps[deck.lanes()/2] = extra;
                } else gaps[deck.lanes()/2 - 1] = 2 * extra;
            }
            double used = deck.widths().stream().mapToDouble(Integer::doubleValue).sum()
                    + gaps.length * deck.gap() + java.util.Arrays.stream(gaps).sum();
            double slack = deck.width() - 2.0 * deck.wall() - used;
            if (slack < 0) continue;
            for (double shift : new double[]{0, -slack/2, slack/2}) {
                var xs = new ArrayList<Double>();
                double edge = -used / 2.0 + shift;
                for (int i = 0; i < deck.lanes(); i++) {
                    xs.add(edge + deck.laneWidth(i)/2.0);
                    edge += deck.laneWidth(i);
                    if (i < gaps.length) edge += deck.gap() + gaps[i];
                }
                result.add(List.copyOf(xs));
            }
        }
        // 한쪽 인접 간격만 넓힌 후보도 포함한다.
        int gapCount = deck.lanes() - 1;
        if (gapCount > 0) {
            for (int widened : new int[]{0, gapCount - 1}) {
                double used = deck.widths().stream().mapToDouble(Integer::doubleValue).sum()
                        + gapCount * deck.gap() + 200;
                if (used + 2.0 * deck.wall() > deck.width()) continue;
                var xs = new ArrayList<Double>();
                double edge = -used / 2.0;
                for (int i = 0; i < deck.lanes(); i++) {
                    xs.add(edge + deck.laneWidth(i) / 2.0);
                    edge += deck.laneWidth(i);
                    if (i < gapCount) edge += deck.gap() + (i == widened ? 200 : 0);
                }
                result.add(List.copyOf(xs));
            }
        }
        return List.copyOf(result);
    }
}
