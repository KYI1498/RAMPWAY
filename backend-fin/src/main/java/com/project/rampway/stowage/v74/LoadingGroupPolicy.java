package com.project.rampway.stowage.v74;

import java.util.*;

/** Simulation policy, not an approved loading plan. Counts simultaneous occupancy. */
public record LoadingGroupPolicy(int mediumLimit, int mixedHeavyLimit, int mixerLimit, int tankerLimit) {
    public LoadingGroupPolicy {
        if (mediumLimit < 0 || mixedHeavyLimit < 0 || mixerLimit < 0 || tankerLimit < 0)
            throw new IllegalArgumentException("Negative group limit");
    }
    public static final LoadingGroupPolicy DEFAULT = new LoadingGroupPolicy(Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE,Integer.MAX_VALUE);
    public boolean allows(Collection<StowageEngine.Vehicle> vehicles) {
        var counts = new EnumMap<VehicleGroup,Integer>(VehicleGroup.class);
        for (var v : vehicles) counts.merge(VehicleGroup.of(v.type()),1,Integer::sum);
        int medium = counts.getOrDefault(VehicleGroup.MEDIUM_TRUCK,0);
        int heavy = counts.getOrDefault(VehicleGroup.HEAVY_SPECIAL,0);
        int mixer = counts.getOrDefault(VehicleGroup.MIXER,0);
        int tanker = counts.getOrDefault(VehicleGroup.TANKER,0);
        if (medium > mediumLimit || mixer > mixerLimit || tanker > tankerLimit) return false;
        if (heavy == 0) return tanker <= tankerLimit;
        return heavy + tanker <= mixedHeavyLimit;
    }
    public boolean canAdd(List<StowageEngine.Placement> placed, StowageEngine.Vehicle candidate) {
        var vehicles = new ArrayList<StowageEngine.Vehicle>();
        for (var p : placed) vehicles.add(p.vehicle());
        vehicles.add(candidate);
        return allows(vehicles);
    }
}
