package com.project.rampway.stowage.v74.balance;

import com.project.rampway.stowage.v74.search.DynamicPlanner;

import com.project.rampway.stowage.v74.*;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** 차량 화물의 중심 편차와 정규화 모멘트. 실제 선박 복원성 모델이 아니다. */
public final class MassWeightedBalanceEvaluator {
    public record Segment(int stop, int activeCount, double weightKg, double gxMm, double gzMm,
                          double ex, double ez, double centerScore, double mxKgM, double mzKgM,
                          double weightRatio, double weightedX, double weightedZ, double weightedScore) {}
    public record Voyage(List<Segment> segments, double centerMax, double centerMean,
                         double weightedMax, double weightedMean, int worstCenterStop,
                         int worstWeightedStop, double maxAbsMx, double maxAbsMz,
                         int maxAbsMxStop, int maxAbsMzStop) {}

    private MassWeightedBalanceEvaluator() {}

    /** 종료 후 출항 없는 마지막 하선은 제외한다. 미래 선적이 없는 현재 계획용. */
    public static Voyage evaluate(DynamicPlanner.Plan plan, double referenceWeightKg, int startStop) {
        Objects.requireNonNull(plan);
        var stops = new TreeSet<Integer>();
        stops.add(startStop);
        int finalExit = plan.result().placements().stream().mapToInt(p -> p.vehicle().exit())
                .max().orElse(startStop);
        for (var p : plan.result().placements()) {
            if (p.vehicle().exit() > startStop && p.vehicle().exit() < finalExit) stops.add(p.vehicle().exit());
        }
        return evaluate(plan.deck(), plan.result().placements(), referenceWeightKg, stops);
    }

    /** 명시된 실제 출항 구간을 평가한다. 중간 빈 출항은 0점이며 목록에 포함된다. */
    public static Voyage evaluate(StowageEngine.Deck deck, Collection<StowageEngine.Placement> placements,
                                  double referenceWeightKg, Collection<Integer> departureStops) {
        Objects.requireNonNull(deck);
        Objects.requireNonNull(placements);
        Objects.requireNonNull(departureStops);
        if (!Double.isFinite(referenceWeightKg) || referenceWeightKg <= 0
                || deck.width() <= 0 || deck.length() <= deck.maneuver()
                || !Double.isFinite(referenceWeightKg * (deck.width() / 2000.0))
                || !Double.isFinite(referenceWeightKg * ((deck.length() - deck.maneuver()) / 2000.0))) {
            throw new IllegalArgumentException("Invalid reference weight or deck dimensions");
        }
        var stops = new TreeSet<Integer>();
        for (var stop : departureStops) {
            if (stop == null || stop < 0 || !stops.add(stop)) throw new IllegalArgumentException("Invalid or duplicate stop");
        }
        for (var p : placements) {
            if (p == null || p.vehicle() == null || !Double.isFinite(p.x()) || !Double.isFinite(p.z())
                    || !Double.isFinite(p.vehicle().kg()) || p.vehicle().kg() <= 0)
                throw new IllegalArgumentException("Invalid placement");
        }
        var segments = new ArrayList<Segment>();
        double maxE=0, sumE=0, maxW=0, sumW=0, maxMx=0, maxMz=0;
        int eStop=-1, wStop=-1, mxStop=-1, mzStop=-1;
        for (int stop : stops) {
            double weight=0, mx=0, mz=0; int count=0;
            for (var p : placements) {
                var vehicle = p.vehicle();
                if (vehicle.board() <= stop && vehicle.exit() > stop) {
                    weight += vehicle.kg();
                    mx += vehicle.kg() * p.x() / 1000.0;
                    mz += vehicle.kg() * (p.z() - BalancePolicy.targetZ(deck)) / 1000.0;
                    count++;
                }
            }
            if (!Double.isFinite(weight) || !Double.isFinite(mx) || !Double.isFinite(mz))
                throw new IllegalArgumentException("Non-finite aggregate");
            double gx=weight==0?Double.NaN:mx*1000/weight;
            double gz=weight==0?Double.NaN:BalancePolicy.targetZ(deck)+mz*1000/weight;
            double ex=weight==0?0:gx/(deck.width()/2.0);
            double ez=weight==0?0:(gz-BalancePolicy.targetZ(deck))/((deck.length()-deck.maneuver())/2.0);
            double score=Math.hypot(ex,ez), ratio=weight/referenceWeightKg;
            double weightedX=mx/(referenceWeightKg*(deck.width()/2000.0));
            double weightedZ=mz/(referenceWeightKg*((deck.length()-deck.maneuver())/2000.0));
            double weighted=Math.hypot(weightedX,weightedZ);
            if (!Double.isFinite(score) || !Double.isFinite(weighted)) throw new IllegalArgumentException("Non-finite score");
            segments.add(new Segment(stop,count,weight,gx,gz,ex,ez,score,mx,mz,ratio,weightedX,weightedZ,weighted));
            if (eStop<0 || score>maxE) {maxE=score;eStop=stop;}
            if (wStop<0 || weighted>maxW) {maxW=weighted;wStop=stop;}
            if (mxStop<0 || Math.abs(mx)>maxMx) {maxMx=Math.abs(mx);mxStop=stop;}
            if (mzStop<0 || Math.abs(mz)>maxMz) {maxMz=Math.abs(mz);mzStop=stop;}
            sumE+=score; sumW+=weighted;
        }
        int n=segments.size();
        return new Voyage(List.copyOf(segments),maxE,n==0?0:sumE/n,maxW,n==0?0:sumW/n,
                eStop,wStop,maxMx,maxMz,mxStop,mzStop);
    }
}
