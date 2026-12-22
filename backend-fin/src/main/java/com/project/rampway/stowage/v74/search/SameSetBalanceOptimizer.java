package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;

import com.project.rampway.stowage.v74.model.PlacementStrategy;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.BalanceObjective;
import com.project.rampway.stowage.v74.balance.MassWeightedBalanceEvaluator;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;

/** 최초 출항 전, 검증된 동일 차량 집합의 완성 계획만 비교한다. */
public final class SameSetBalanceOptimizer {
    public record Outcome(DynamicPlanner.Plan plan, BalanceObjective objective, String candidateSource,
                          boolean baselineUsed, int completeCandidates, int evaluatedLanePatterns,
                          boolean limitReached, long elapsedNanos,
                          MassWeightedBalanceEvaluator.Voyage baselineMetrics,
                          MassWeightedBalanceEvaluator.Voyage finalMetrics) {}

    private final LoadingGroupPolicy policy;
    private final AdaptiveStowagePlanner.Config config;
    private final int stepMm;
    private final int maxPasses;

    public SameSetBalanceOptimizer() {
        this(LoadingGroupPolicy.DEFAULT, AdaptiveStowagePlanner.Config.defaults(), 250, 5);
    }
    public SameSetBalanceOptimizer(LoadingGroupPolicy policy, AdaptiveStowagePlanner.Config config,
                                   int stepMm, int maxPasses) {
        this.policy=Objects.requireNonNull(policy);
        this.config=Objects.requireNonNull(config);
        if(stepMm<=0 || maxPasses<0)throw new IllegalArgumentException("Invalid refinement limits");
        this.stepMm=stepMm;
        this.maxPasses=maxPasses;
    }

    /** baseline은 모든 입력 차량을 포함한 독립 검증 가능 계획이어야 한다. */
    public Outcome optimize(StowageEngine.Deck deck, int stop, List<StowageEngine.Vehicle> input,
                            DynamicPlanner.Plan baseline, double referenceWeightKg,
                            PlacementStrategy strategy, BalanceObjective objective) {
        Objects.requireNonNull(deck);Objects.requireNonNull(input);Objects.requireNonNull(baseline);
        Objects.requireNonNull(strategy);Objects.requireNonNull(objective);
        var vehicles=List.copyOf(input);
        if (!sameDeck(deck,baseline.deck())) throw new IllegalArgumentException("Baseline deck mismatch");
        var validator=new PlacementValidator(policy);
        validator.validate(baseline,stop,List.of(),vehicles);
        if(!baseline.result().rejected().isEmpty()) throw new IllegalArgumentException("Fixed baseline must include all vehicles");
        var initialMetrics=MassWeightedBalanceEvaluator.evaluate(baseline,referenceWeightKg,stop);
        BiPredicate<DynamicPlanner.Plan,DynamicPlanner.Plan> better=(a,b)->better(a,b,objective,referenceWeightKg,stop);
        long start=System.nanoTime();
        DynamicPlanner.Plan best=baseline;
        String source="BASELINE";
        int complete=1;
        var adaptive=new AdaptiveStowagePlanner(policy,config);
        // 불완전한 후보는 최종 비교에서 제외한다. 부분 배치에 새 점수를 적용하지 않는다.
        var search=adaptive.initial(deck,stop,vehicles,strategy,false,null);
        for(var candidate:search.candidates()) {
            var plan=candidate.plan();
            if(!plan.result().rejected().isEmpty() || plan.result().placements().size()!=vehicles.size()) continue;
            validator.validate(plan,stop,List.of(),vehicles);
            complete++;
            if(better.test(plan,best)){best=plan;source=candidate.strategy().name();}
        }
        // 먼저 완성된 후보를 비교하고 최선의 후보에만 제한된 지역 탐색을 적용한다.
        var refined=PlanRefiner.refine(best,stop,vehicles,stepMm,maxPasses,validator,better);
        if(better.test(refined,best)){best=refined;source+="_REFINED";}
        validator.validate(best,stop,List.of(),vehicles);
        int patterns=search.candidates().stream().mapToInt(AdaptiveStowagePlanner.Candidate::evaluatedPatterns).sum();
        boolean limited=search.candidates().stream().anyMatch(AdaptiveStowagePlanner.Candidate::limitReached);
        return new Outcome(best,objective,source,best==baseline,complete,patterns,limited,System.nanoTime()-start,
                initialMetrics,MassWeightedBalanceEvaluator.evaluate(best,referenceWeightKg,stop));
    }

    private static boolean better(DynamicPlanner.Plan candidate,DynamicPlanner.Plan current,
                                  BalanceObjective objective,double referenceWeightKg,int stop) {
        if(objective==BalanceObjective.CENTER_OFFSET) return PlanComparator.better(candidate,current);
        var a=MassWeightedBalanceEvaluator.evaluate(candidate,referenceWeightKg,stop);
        var b=MassWeightedBalanceEvaluator.evaluate(current,referenceWeightKg,stop);
        int max=Double.compare(a.weightedMax(),b.weightedMax());
        if(max!=0)return max<0;
        int mean=Double.compare(a.weightedMean(),b.weightedMean());
        if(mean!=0)return mean<0;
        int center=Double.compare(a.centerMax(),b.centerMax());
        if(center!=0)return center<0;
        int centerMean=Double.compare(a.centerMean(),b.centerMean());
        if(centerMean!=0)return centerMean<0;
        return PlanComparator.better(candidate,current);
    }

    private static boolean sameDeck(StowageEngine.Deck a,StowageEngine.Deck b) {
        return a.width()==b.width() && a.length()==b.length() && a.height()==b.height()
                && a.maneuver()==b.maneuver() && a.gap()==b.gap() && a.wall()==b.wall()
                && Double.compare(a.maxKg(),b.maxKg())==0;
    }
}
