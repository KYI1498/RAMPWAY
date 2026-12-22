package com.project.rampway.stowage.v74.geometry;

import com.project.rampway.stowage.v74.*;

/** Positive-area footprint intersection applies this maximum height. */
public record HeightZone(String id, double minX, double maxX, double minZ, double maxZ,
                         int maxVehicleHeightMm, String heightSource,
                         Double clearHeightMm, Double verticalClearanceMm) {
    public HeightZone {
        if (id == null || id.isBlank() || heightSource == null || heightSource.isBlank()
                || !Double.isFinite(minX) || !Double.isFinite(maxX) || !Double.isFinite(minZ)
                || !Double.isFinite(maxZ) || minX >= maxX || minZ >= maxZ || maxVehicleHeightMm <= 0
                || (clearHeightMm != null && (!Double.isFinite(clearHeightMm) || clearHeightMm <= 0))
                || (verticalClearanceMm != null && (!Double.isFinite(verticalClearanceMm) || verticalClearanceMm < 0)))
            throw new IllegalArgumentException("Invalid height zone");
    }
    public boolean overlaps(double x, double z, double width, double length) {
        return x-width/2 < maxX && x+width/2 > minX && z-length/2 < maxZ && z+length/2 > minZ;
    }
}
