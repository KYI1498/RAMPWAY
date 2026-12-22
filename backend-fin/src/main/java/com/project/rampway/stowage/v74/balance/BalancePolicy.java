package com.project.rampway.stowage.v74.balance;

import com.project.rampway.stowage.v74.*;
/** Simulation reference only, not ship trim. */
public final class BalancePolicy {
    private BalancePolicy() {}
    public static double targetX(StowageEngine.Deck d) { return 0; }
    public static double xNorm(StowageEngine.Deck d) { return d.width()/2.0; }
    public static double zNorm(StowageEngine.Deck d) { return (d.length()-d.maneuver())/2.0; }
    public static double targetZ(StowageEngine.Deck d) { return (d.length()+d.maneuver())/2.0; }
}
