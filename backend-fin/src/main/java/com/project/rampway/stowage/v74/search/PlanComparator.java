package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.balance.BalanceEvaluator;
import com.project.rampway.stowage.v74.*;

/** 적재 대수를 우선하고, 그 다음 균형과 하선 거리를 비교한다. */
public final class PlanComparator {
    public static boolean better(DynamicPlanner.Plan candidate, DynamicPlanner.Plan current) {
        int count = Integer.compare(candidate.result().placements().size(), current.result().placements().size());
        if (count != 0) {
            return count > 0;
        }

        var candidateMetrics = BalanceEvaluator.evaluate(candidate);
        var currentMetrics = BalanceEvaluator.evaluate(current);
        int worst = Double.compare(candidateMetrics.voyageBalanceScore(), currentMetrics.voyageBalanceScore());
        if (worst != 0) {
            return worst < 0;
        }
        int mean = Double.compare(candidateMetrics.meanBalanceScore(), currentMetrics.meanBalanceScore());
        if (mean != 0) {
            return mean < 0;
        }
        if (Math.abs(candidateMetrics.heavyDistance() - currentMetrics.heavyDistance()) > 1e-9) {
            return candidateMetrics.heavyDistance() < currentMetrics.heavyDistance();
        }
        return distance(candidate) < distance(current);
    }

    private static double distance(DynamicPlanner.Plan plan) {
        return plan.result().placements().stream().mapToDouble(placement -> placement.z()).sum();
    }
}
