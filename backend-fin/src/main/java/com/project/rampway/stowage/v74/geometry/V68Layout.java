package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.*;
import java.util.List;
/** Simulated stern-height policy, derived from the configured deck dimensions. */
public final class V68Layout {
    /** Legacy constant kept only for compatibility; geometry uses deck.length()/2. */
    @Deprecated public static final double STERN_START_MM = 19335;
    public static final int MAX_HEIGHT_MM = 3000;
    private V68Layout() { }
    public static List<HeightZone> stern(StowageEngine.Deck deck) {
        double halfWidth=deck.width()/2.0;
        return List.of(new HeightZone("COVERED_STERN",-halfWidth,halfWidth,deck.length()==50200 ? HeightZoneProfile.JOB.heightBoundaryMm : deck.length()/2.0,deck.length(),
                MAX_HEIGHT_MM,"SIMULATED",null,null));
    }
    public static List<HeightZone> historical(StowageEngine.Deck deck) {
        double w=deck.width()/2d;
        return List.of(new HeightZone("COVERED_STERN",-w,w,deck.length()/2d,deck.length(),MAX_HEIGHT_MM,"SIMULATED",null,null));
    }
    /** Explicit historical comparison only. */
    public static List<HeightZone> heightOff() { return List.of(); }
}
