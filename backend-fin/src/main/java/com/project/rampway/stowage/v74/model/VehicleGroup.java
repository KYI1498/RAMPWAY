package com.project.rampway.stowage.v74.model;

import com.project.rampway.stowage.v74.*;

public enum VehicleGroup {
    PASSENGER, LIGHT_TRUCK, MEDIUM_TRUCK, HEAVY_SPECIAL, MIXER, TANKER;
    public static VehicleGroup of(VehicleType type) {
        return switch (type) {
            case SMALL, MEDIUM, LARGE -> PASSENGER;
            case TRUCK_1T -> LIGHT_TRUCK;
            case TRUCK_5T, TRACK -> MEDIUM_TRUCK;
            case MIXER -> MIXER;
            case TANKER_20KL -> TANKER;
            default -> HEAVY_SPECIAL;
        };
    }
}
