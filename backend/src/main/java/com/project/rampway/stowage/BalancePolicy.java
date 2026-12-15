package com.project.rampway.stowage;
/** Simulation reference only, not ship trim. */
public final class BalancePolicy {
    private BalancePolicy() {}
    public static double targetZ(StowageEngine.Deck d) { return (d.length()+d.maneuver())/2.0; }
}
