package com.project.rampway.stowage.v74;

import java.util.Collection;

/** Final parking contract. Transit clearance is deliberately not used here. */
public final class ParkedPlacementValidation {
    private ParkedPlacementValidation() {}

    public static String failure(ZonePlan.Car car, Collection<ZonePlan.Car> active) {
        var v=car.v();
        if(car.left() < -5800 || car.right() > 5800 || car.lo() < 6600 || car.hi() > 49600) return "PARK_WALL_CLEARANCE";
        if(v.height()>HeightZoneProfile.JOB.openMaxHeightMm ||
                (v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm && car.hi()>HeightZoneProfile.JOB.heightBoundaryMm)) return "PARK_HEIGHT";
        if(car.right()>-1400 && car.left()<1400 && car.hi()>41900) return "PARK_CASING_EXCLUSION";
        for(var other:active) if(other.v().id()!=v.id() && ZoneReplay.gap(car,other)<600)
            return "PARK_VEHICLE_CLEARANCE:"+other.v().id();
        return null;
    }
}
