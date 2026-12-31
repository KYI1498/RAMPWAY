package com.project.rampway.stowage.v74;

import com.project.rampway.vehicles.entity.VehicleModel;
import java.util.Locale;

// 모델 ID는 DB마다 달라질 수 있어 차종과 모델 설명으로 엔진 분류를 결정한다.
public final class V74VehicleModelClassifier {
    private V74VehicleModelClassifier() {}

    public static VehicleType classify(VehicleModel model) {
        if (model == null || model.getVehicleType() == null || model.getLengthMm() == null
                || model.getWidthMm() == null || model.getHeightMm() == null
                || model.getLengthMm() <= 0 || model.getWidthMm() <= 0 || model.getHeightMm() <= 0) return null;
        String name = ((model.getModelName() == null ? "" : model.getModelName()) + " "
                + (model.getTrimName() == null ? "" : model.getTrimName())).toUpperCase(Locale.ROOT);
        return switch (model.getVehicleType()) {
            case "PASSENGER_CAR" -> model.getLengthMm() <= 4000 && model.getWidthMm() <= 1750
                    ? VehicleType.SMALL : model.getLengthMm() <= 5100 && model.getWidthMm() <= 2000
                    ? VehicleType.MEDIUM : VehicleType.LARGE;
            case "BUS" -> VehicleType.BUS;
            case "TRUCK" -> {
                if (name.contains("믹서") || name.contains("MIXER")) yield VehicleType.MIXER;
                if (name.contains("펌프") || name.contains("PUMP")) yield VehicleType.PUMP;
                if (name.contains("덤프") || name.contains("DUMP")) yield VehicleType.DUMP;
                if (name.contains("트레일러") || name.contains("샤시") || name.contains("TRAILER")) yield VehicleType.TRAILER;
                if (name.contains("탱크") || name.contains("TANKER")) yield VehicleType.TANKER_20KL;
                if (name.matches(".*(?<![0-9])25\\s*톤.*")) yield VehicleType.TRUCK_25T;
                if (name.matches(".*(?<![0-9])18\\s*톤.*")) yield VehicleType.TRUCK_18T;
                if (name.matches(".*(?<![0-9])5\\s*톤.*")) yield VehicleType.TRUCK_5T;
                if (name.matches(".*(?<![0-9])1\\s*톤.*") || name.contains("포터")) yield VehicleType.TRUCK_1T;
                yield null;
            }
            case "OTHER" -> {
                if (name.contains("굴착") || name.contains("포크레인") || name.contains("EXCAVATOR")) yield VehicleType.EXCAVATOR;
                if (name.contains("트랙터") || name.contains("6140R") || name.contains("6150R")) yield VehicleType.TRACK;
                yield null;
            }
            default -> null;
        };
    }

    public static boolean compatible(VehicleType type, String vehicleType) {
        if (type == null || vehicleType == null) return false;
        return switch (type) {
            case SMALL, MEDIUM, LARGE -> vehicleType.equals("PASSENGER_CAR");
            case BUS -> vehicleType.equals("BUS");
            case TRACK, EXCAVATOR -> vehicleType.equals("OTHER");
            default -> vehicleType.equals("TRUCK");
        };
    }
}
