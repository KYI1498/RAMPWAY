package com.project.rampway.stowage.v74.search;

import com.project.rampway.stowage.v74.*;

import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/** 검증된 최초 배치의 Z 좌표를 지역 탐색한다. 전역 최적해를 보장하지 않는다. */
public final class PlanRefiner {
    public static DynamicPlanner.Plan refine(
            DynamicPlanner.Plan original, int stop, List<StowageEngine.Vehicle> arrivals,
            int stepMm, int maxPasses) {
        return refine(original, stop, arrivals, stepMm, maxPasses, new PlacementValidator());
    }

    static DynamicPlanner.Plan refine(
            DynamicPlanner.Plan original, int stop, List<StowageEngine.Vehicle> arrivals,
            int stepMm, int maxPasses, PlacementValidator validator) {
        return refine(original, stop, arrivals, stepMm, maxPasses, validator, PlanComparator::better);
    }

    static DynamicPlanner.Plan refine(
            DynamicPlanner.Plan original, int stop, List<StowageEngine.Vehicle> arrivals,
            int stepMm, int maxPasses, PlacementValidator validator,
            BiPredicate<DynamicPlanner.Plan, DynamicPlanner.Plan> better) {
        if (stepMm <= 0 || maxPasses < 0) {
            throw new IllegalArgumentException("Invalid search limit");
        }
        validator.validate(original, stop, List.of(), arrivals);
        var best = original;

        for (int pass = 0; pass < maxPasses; pass++) {
            boolean changed = false;
            for (int i = 0; i < best.result().placements().size(); i++) {
                var current = best;
                var placement = current.result().placements().get(i);
                var deck = current.deck();
                double low = deck.maneuver() + deck.wall() + placement.vehicle().length() / 2.0;
                double high = deck.length() - deck.wall() - placement.vehicle().length() / 2.0;

                for (double z = low; z <= high; z += stepMm) {
                    var placements = new ArrayList<>(current.result().placements());
                    placements.set(i, new StowageEngine.Placement(
                            placement.vehicle(), placement.lane(), placement.x(), z, placement.loadingOrder()));
                    var result = current.result();
                    var trial = new DynamicPlanner.Plan(deck, new StowageEngine.Result(
                            List.copyOf(placements), result.rejected(), result.kg(), result.momentKgM()));
                    try {
                        validator.validate(trial, stop, List.of(), arrivals);
                    } catch (IllegalStateException ex) {
                        continue;
                    }
                    if (better.test(trial, best)) {
                        best = trial;
                    }
                }
                if (best != current) {
                    changed = true;
                }
            }
            if (!changed) {
                break;
            }
        }
        return best;
    }
}
