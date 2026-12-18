package com.project.rampway.stowage;

import java.util.List;

/** 기항지에서 이미 선적된 차량의 좌표와 중량 그룹 제한을 검증한다. */
public final class V67StopTest {
    public static void main(String[] args) {
        var base = V66Fixtures.deck(300, 1);
        var obstacles = V66Fixtures.obstacles(base, 5000);
        var deck = new StowageEngine.Deck(base.width(), base.length(), base.height(),
                base.maneuver(), base.gap(), 300, base.maxKg(), List.of(2495, 2495));
        var geometry = DeckGeometry.centered(deck, obstacles);
        var early = V63Tests.vehicle(51, 7, 0, 0, 1);
        var later = V63Tests.vehicle(52, 8, 0, 0, 4);
        var initial = new StowageEngine().plan(deck, 0, List.of(), List.of(early, later), geometry);
        if (initial.placements().size() != 2) throw new AssertionError("initial group limit");
        var fixed = initial.placements().stream().filter(p -> p.vehicle().exit() > 1).toList();
        var incoming = V63Tests.vehicle(53, 7, 0, 1, 3);
        var previous = new CasingPlanner.LayoutPlan(new DynamicPlanner.Plan(deck, initial), geometry);
        var next = new RecoveryPlanner(LoadingGroupPolicy.DEFAULT, V63Tests.BUDGET).next(
                previous, 1, fixed, List.of(incoming), PlacementStrategy.AUTO,
                BalanceObjective.MASS_WEIGHTED_MOMENT);
        new PlacementValidator().validate(next.plan(), 1, fixed, List.of(incoming), next.geometry());
        if (next.plan().result().placements().size() != 2 ||
                !fixed.stream().allMatch(p -> next.plan().result().placements().stream().anyMatch(q ->
                    q.vehicle().equals(p.vehicle()) && q.lane() == p.lane() && q.x() == p.x() && q.z() == p.z()))) {
            throw new AssertionError("fixed coordinates or group capacity changed");
        }
        System.out.println("PASS stop transition fixed coordinates, group limit, and casing validation");
    }
}
