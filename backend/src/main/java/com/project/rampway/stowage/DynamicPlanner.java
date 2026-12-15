package com.project.rampway.stowage;

import java.util.*;

/** 최초 선적 전 차선 구성 탐색. 선적 후에는 기존 차선 유지. */
public final class DynamicPlanner {
    private static final int MAX_LANES = 5;
    private static final int MAX_WIDTH_CLASSES = 8;
    private static final int MEDIUM_WIDTH = 1835;
    private final StowageEngine engine;
    private final PlacementValidator validator;
    private final List<StowageEngine> engines;

    public record Plan(StowageEngine.Deck deck, StowageEngine.Result result) {}

    public DynamicPlanner() {
        this(LoadingGroupPolicy.DEFAULT);
    }
    public DynamicPlanner(LoadingGroupPolicy policy) {
        validator = new PlacementValidator(policy);
        engine = new StowageEngine(0.5, false, 0, policy);
        var candidates = new ArrayList<StowageEngine>();
        for (double w : new double[]{0, .5, 2}) candidates.add(new StowageEngine(w, false, 0, policy));
        for (double w : new double[]{0, .25, 1}) {
            candidates.add(new StowageEngine(w, true, 1, policy));
            candidates.add(new StowageEngine(w, true, 3, policy));
        }
        engines = List.copyOf(candidates);
    }
    public DynamicPlanner(double positionWeight) { validator = new PlacementValidator(); engine = new StowageEngine(positionWeight); engines = List.of(engine); }

    /** 최초 선적: 가능한 차선 조합 중 최적 후보 선택. */
    public Plan initial(StowageEngine.Deck base, int stop, List<StowageEngine.Vehicle> vehicles) {
        List<Integer> classes = widthClasses(base, vehicles);
        Plan baseline = evaluate(base, stop, vehicles);
        Plan best = search(base, stop, vehicles, classes, new ArrayList<>(), 0, baseline);
        return PlanRefiner.refine(best, stop, vehicles, 250, 5, validator);
    }

    private List<Integer> widthClasses(StowageEngine.Deck base, List<StowageEngine.Vehicle> vehicles) {
        var widths = new TreeSet<Integer>();
        widths.add(MEDIUM_WIDTH);
        for (var vehicle : vehicles) {
            if (vehicle.width() <= base.width() - 2L * base.wall()) widths.add(vehicle.width());
        }
        List<Integer> classes = new ArrayList<>(widths);
        if (classes.size() <= MAX_WIDTH_CLASSES) return classes;
        var reduced = new TreeSet<Integer>();
        for (int i = 0; i < MAX_WIDTH_CLASSES; i++) {
            reduced.add(classes.get(i * (classes.size() - 1) / (MAX_WIDTH_CLASSES - 1)));
        }
        return new ArrayList<>(reduced);
    }

    /** DFS: 갑판 폭을 초과하는 조합은 탐색하지 않는다. */
    private Plan search(StowageEngine.Deck base, int stop, List<StowageEngine.Vehicle> vehicles,
                        List<Integer> classes, List<Integer> path, long usedWidth, Plan best) {
        if (!path.isEmpty()) {
            var deck = new StowageEngine.Deck(base.width(), base.length(), base.height(),
                    base.maneuver(), base.gap(), base.wall(), base.maxKg(), path);
            Plan candidate = evaluate(deck, stop, vehicles);
            if (better(candidate, best)) best = candidate;
        }
        if (path.size() >= MAX_LANES) return best;
        for (int width : classes) {
            long nextWidth = usedWidth + width + (path.isEmpty() ? 0 : base.gap());
            if (nextWidth + 2L * base.wall() > base.width()) continue;
            path.add(width);
            best = search(base, stop, vehicles, classes, path, nextWidth, best);
            path.removeLast();
        }
        return best;
    }

    private Plan evaluate(StowageEngine.Deck deck, int stop, List<StowageEngine.Vehicle> vehicles) {
        Plan best = null;
        for (var candidateEngine : engines) {
            var candidate = new Plan(deck, candidateEngine.plan(deck, stop, List.of(), vehicles));
            if (best == null || better(candidate, best)) best = candidate;
        }
        return best;
    }

    /** 적재율과 균형의 절충. 계수는 실험용이며 안전 기준이 아니다. */
    private boolean better(Plan candidate, Plan best) {
        return PlanComparator.better(candidate,best);
    }

    private double unusedLaneWidth(Plan p) {
        double waste = 0;
        for (int i=0;i<p.deck().lanes();i++) {
            final int lane=i;
            int used=p.result().placements().stream().filter(v->v.lane()==lane)
                    .mapToInt(v->v.vehicle().width()).max().orElse(0);
            waste += p.deck().laneWidth(i)-used;
        }
        return waste/p.deck().width();
    }

    /** 중간 기항지: 기존 차선 및 잔류 차량 위치 유지. */
    public Plan next(Plan previous, int stop, List<StowageEngine.Placement> actualRemaining,
                     List<StowageEngine.Vehicle> arrivals) {
        Plan best = null;
        for (var e : engines) {
            var candidate = new Plan(previous.deck(), e.plan(previous.deck(), stop, actualRemaining, arrivals));
            if (best == null || better(candidate, best)) best = candidate;
        }
        return best;
    }
}
