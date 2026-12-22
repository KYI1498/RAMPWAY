package com.project.rampway.stowage.v74.balance;

import com.project.rampway.stowage.v74.search.DynamicPlanner;

import com.project.rampway.stowage.v74.*;

import java.util.TreeSet;

/** 현재 선적 차량의 하선 구간별 무게 분포를 평가한다. 선박 복원성 검증은 포함하지 않는다. */
public final class BalanceEvaluator {
    public record Metrics(
            double worstMoment,
            double normalizedWorst,
            double heavyDistance,
            double longitudinalOffset,
            double worstLongitudinalOffset,
            double normalizedLongitudinal,
            double worstLongitudinalMoment,
            double voyageBalanceScore,
            double meanBalanceScore) {}

    public static Metrics evaluate(DynamicPlanner.Plan plan) {
        var placements = plan.result().placements();
        var deck = plan.deck();
        double targetZMetres = BalancePolicy.targetZ(deck) / 1000;
        double heavyWeight = 0;
        double weightedHeavyDistance = 0;
        double initialLongitudinalMoment = 0;

        // 최초 출항과 각 하선 이후의 상태를 평가한다. 빈 상태는 평균에서 제외한다.
        var stops = new TreeSet<Integer>();
        stops.add(Integer.MIN_VALUE);
        for (var placement : placements) {
            var vehicle = placement.vehicle();
            stops.add(vehicle.exit());
            initialLongitudinalMoment += vehicle.kg() * (placement.z() / 1000 - targetZMetres);
            if (vehicle.type().prefersCenter()) {
                heavyWeight += vehicle.kg();
                weightedHeavyDistance += vehicle.kg() * Math.abs(placement.x()) / 1000;
            }
        }

        double worstMoment = 0;
        double normalizedWorst = 0;
        double worstLongitudinalOffset = 0;
        double normalizedLongitudinal = 0;
        double worstLongitudinalMoment = 0;
        double maxCombined = 0;
        double sumCombined = 0;
        int segments = 0;

        for (int stop : stops) {
            double weight = 0;
            double transverseMoment = 0;
            double longitudinalMoment = 0;
            for (var placement : placements) {
                if (placement.vehicle().exit() > stop) {
                    weight += placement.vehicle().kg();
                    transverseMoment += StowageEngine.moment(placement);
                    longitudinalMoment += placement.vehicle().kg()
                            * (placement.z() / 1000 - targetZMetres);
                }
            }
            if (weight == 0) {
                continue;
            }

            worstMoment = Math.max(worstMoment, Math.abs(transverseMoment));
            normalizedWorst = Math.max(normalizedWorst, Math.abs(transverseMoment) / (weight * deck.width() / 2000));
            double combined = Math.hypot(
                    transverseMoment / (weight * deck.width() / 2000),
                    longitudinalMoment / (weight * (deck.length() - deck.maneuver()) / 2000));
            maxCombined = Math.max(maxCombined, combined);
            sumCombined += combined;
            segments++;
            worstLongitudinalMoment = Math.max(worstLongitudinalMoment, Math.abs(longitudinalMoment));
            worstLongitudinalOffset = Math.max(worstLongitudinalOffset, Math.abs(longitudinalMoment) / weight);
            normalizedLongitudinal = Math.max(normalizedLongitudinal,
                    Math.abs(longitudinalMoment) / (weight * (deck.length() - deck.maneuver()) / 2000));
        }

        return new Metrics(
                worstMoment,
                normalizedWorst,
                heavyWeight == 0 ? 0 : weightedHeavyDistance / heavyWeight,
                plan.result().kg() == 0 ? 0 : Math.abs(initialLongitudinalMoment) / plan.result().kg(),
                worstLongitudinalOffset,
                normalizedLongitudinal,
                worstLongitudinalMoment,
                maxCombined,
                segments == 0 ? 0 : sumCombined / segments);
    }
}
