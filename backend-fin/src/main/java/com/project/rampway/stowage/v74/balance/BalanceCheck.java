package com.project.rampway.stowage.v74.balance;

import com.project.rampway.stowage.v74.StowageEngine;

import com.project.rampway.stowage.v74.search.DynamicPlanner;
import com.project.rampway.stowage.v74.search.PlanRefiner;

import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** V6.1과 현재 배치를 동일한 차량 집합으로 비교하는 실행용 검사. */
public class BalanceCheck {
    static StowageEngine.Vehicle v(
            long id, VehicleType type, int length, int width, int height, double kg, int exit) {
        return new StowageEngine.Vehicle(
                id, type, id == 103 ? PriorityType.WHITELIST : PriorityType.GENERAL,
                length, width, height, kg, 0, exit);
    }

    public static void main(String[] args) {
        var cars = List.of(
                v(100, VehicleType.SMALL, 3595, 1595, 1460, 1300, 1),
                v(101, VehicleType.MEDIUM, 4845, 1835, 1455, 1550, 2),
                v(102, VehicleType.LARGE, 5460, 1900, 1495, 2000, 3),
                v(103, VehicleType.TRUCK_5T, 8660, 2420, 2660, 10930, 4),
                v(104, VehicleType.TRUCK_1T, 5135, 1740, 1970, 2805, 1),
                v(105, VehicleType.TRACK, 4855, 2310, 2915, 6520, 2),
                v(107, VehicleType.TRUCK_18T, 12610, 2490, 2870, 32870, 4),
                v(109, VehicleType.MIXER, 8315, 2490, 3835, 20000, 2),
                v(111, VehicleType.DUMP, 8990, 2490, 3200, 18000, 4));
        var deck = new StowageEngine.Deck(
                12175, 38670, 4500, 6000, 600, 300, 175277 * .8, List.of(2495, 3340, 3340));

        long[] ids = {107, 111, 103, 102, 109, 105, 101, 104, 100};
        int[] lanes = {1, 1, 2, 0, 0, 2, 2, 2, 0};
        double[] zs = {22335, 10935, 34040, 35640, 24867.7, 22335, 16885, 11295, 18312.7};
        var placements = new ArrayList<StowageEngine.Placement>();
        for (int i = 0; i < ids.length; i++) {
            long id = ids[i];
            var vehicle = cars.stream().filter(car -> car.id() == id).findFirst().orElseThrow();
            placements.add(new StowageEngine.Placement(vehicle, lanes[i], deck.x(lanes[i]), zs[i], i + 1));
        }
        double kg = placements.stream().mapToDouble(p -> p.vehicle().kg()).sum();
        double moment = placements.stream().mapToDouble(StowageEngine::moment).sum();
        var old = new DynamicPlanner.Plan(deck,
                new StowageEngine.Result(List.copyOf(placements), List.of(), kg, moment));
        new PlacementValidator().validate(old, 0, List.of(), cars);

        var empty = new DynamicPlanner.Plan(deck, new StowageEngine.Result(List.of(), List.of(), 0, 0));
        if (BalanceEvaluator.evaluate(empty).voyageBalanceScore() != 0) {
            throw new AssertionError("empty");
        }
        var center = new StowageEngine.Placement(cars.get(0), 0, 0, BalancePolicy.targetZ(deck), 1);
        var one = new DynamicPlanner.Plan(deck,
                new StowageEngine.Result(List.of(center), List.of(), center.vehicle().kg(), 0));
        if (BalanceEvaluator.evaluate(one).voyageBalanceScore() != 0) {
            throw new AssertionError("center");
        }

        long start = System.nanoTime();
        var next = new DynamicPlanner().initial(deck, 0, cars);
        long elapsed = (System.nanoTime() - start) / 1_000_000;
        new PlacementValidator().validate(next, 0, List.of(), cars);
        var refined = PlanRefiner.refine(old, 0, cars, 250, 5);
        new PlacementValidator().validate(refined, 0, List.of(), cars);

        var refinedMetrics = BalanceEvaluator.evaluate(refined);
        System.out.printf(Locale.ROOT, "refined worst=%.8f mean=%.8f%n",
                refinedMetrics.voyageBalanceScore(), refinedMetrics.meanBalanceScore());
        var oldMetrics = BalanceEvaluator.evaluate(old);
        var nextMetrics = BalanceEvaluator.evaluate(next);
        System.out.printf(Locale.ROOT, "V6.1 count=%d worst=%.8f mean=%.8f%n",
                placements.size(), oldMetrics.voyageBalanceScore(), oldMetrics.meanBalanceScore());
        System.out.printf(Locale.ROOT, "candidate count=%d worst=%.8f mean=%.8f time_ms=%d lanes=%s%n",
                next.result().placements().size(), nextMetrics.voyageBalanceScore(),
                nextMetrics.meanBalanceScore(), elapsed, next.deck().widths());

        for (int stop = 0; stop <= 3; stop++) {
            final int currentStop = stop;
            for (var plan : List.of(old, refined)) {
                var remaining = plan.result().placements().stream()
                        .filter(p -> p.vehicle().exit() > currentStop).toList();
                double weight = remaining.stream().mapToDouble(p -> p.vehicle().kg()).sum();
                double x = remaining.stream().mapToDouble(p -> p.vehicle().kg() * p.x()).sum() / weight;
                double z = remaining.stream().mapToDouble(p -> p.vehicle().kg() * p.z()).sum() / weight;
                System.out.printf(Locale.ROOT, "%s stop=%d n=%d kg=%.0f Gx_m=%.5f Gz_m=%.5f E=%.8f%n",
                        plan == old ? "old" : "refined", stop, remaining.size(), weight, x / 1000, z / 1000,
                        Math.hypot(x / (deck.width() / 2.0),
                                (z - BalancePolicy.targetZ(deck)) / ((deck.length() - deck.maneuver()) / 2.0)));
            }
        }
        if (next.result().placements().size() != 9) {
            throw new AssertionError("fixed set incomplete");
        }
    }
}
