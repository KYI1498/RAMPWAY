package com.project.rampway.stowage.v74.model;

import com.project.rampway.stowage.v74.*;

public enum VehicleType {
    SMALL, MEDIUM, LARGE, TRUCK_5T, TRUCK_1T, TRACK, BUS,
    TRUCK_18T, TRUCK_25T, MIXER, PUMP, DUMP, EXCAVATOR, TRAILER, TANKER_20KL;

    public boolean prefersCenter() {
        return this != SMALL && this != MEDIUM && this != LARGE;
    }
}
