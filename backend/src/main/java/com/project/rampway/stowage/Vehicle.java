package com.project.rampway.stowage;

import com.project.rampway.stowage.PriorityType;
import com.project.rampway.stowage.VehicleType;

public record Vehicle(
        long id,
        VehicleType type,
        PriorityType priority,
        int length,
        int width,
        int height,
        double kg,
        int board,
        int exit
) {

    public Vehicle {
        if (type == null
                || priority == null
                || length <= 0
                || width <= 0
                || height <= 0
                || !Double.isFinite(kg)
                || kg <= 0
                || board >= exit) {

            throw new IllegalArgumentException(
                    "Invalid vehicle"
            );
        }
    }
}