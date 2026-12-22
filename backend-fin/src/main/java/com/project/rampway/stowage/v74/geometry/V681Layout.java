package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.*;
import java.util.List;
/** Candidate B is a virtual deck, not a measurement of a real ship. */
public final class V681Layout {
    public static final int WIDTH_MM=12800, LENGTH_MM=50200, MANEUVER_MM=6000;
    public static final double REFERENCE_WEIGHT_KG=175277;
    private V681Layout() { }
    public static StowageEngine.Deck deck(double capRatio, List<Integer> widths) {
        if (!Double.isFinite(capRatio) || capRatio<=0 || capRatio>1) throw new IllegalArgumentException("Invalid cap ratio");
        return new StowageEngine.Deck(WIDTH_MM,LENGTH_MM,HeightZoneProfile.JOB.openMaxHeightMm,MANEUVER_MM,600,600,REFERENCE_WEIGHT_KG*capRatio,widths);
    }
    public static List<DeckObstacle> casing(StowageEngine.Deck deck) {
        return V671Layout.defaultCasing(deck);
    }
}
