package com.project.rampway.placement.admin.service;

import java.util.HashMap;
import tools.jackson.databind.JsonNode;

/** 등록된 램프 제원과 재검증된 이동 경로를 비교한다. */
final class RampGeometryValidation {
    private RampGeometryValidation() {}

    // 시연에서는 실측 제원이 있으면 동일한 물리 검증을 사용하고, 없으면 등록된 가정 치수만 비교한다.
    // 가정 치수 통과는 경사·허용하중·실제 게이트 검증 완료를 뜻하지 않는다.
    static String demoFailure(JsonNode input, JsonNode result, boolean december30Seed) {
        var decks = input.path("decks");
        if (!decks.isArray() || decks.size() != 1) return "RAMP_DECK_REQUIRED";
        var layout = decks.get(0).path("layoutData");
        var ramps = layout.path("ramps");
        if (ramps.isArray() && ramps.size() == 1
                && ramps.get(0).path("physical_verified").asBoolean(false)) {
            return failure(input, result);
        }
        var assumption = layout.path("demo_ramp_assumption");
        double width = positive(assumption, "width_mm");
        double length = positive(assumption, "length_mm");
        // 12월 30일 시연 시드에만 합의한 가정 치수를 사용한다. 실측값으로 저장하지 않는다.
        if (december30Seed && (width <= 0 || length <= 0)) {
            width = 4600;
            length = 5800;
        }
        if (width <= 0 || length <= 0) return "RAMP_GEOMETRY_REQUIRED";
        var vehicles = new HashMap<Long, JsonNode>();
        for (var vehicle : input.path("fullManifest")) vehicles.put(vehicle.path("id").asLong(), vehicle);
        for (var vehicle : input.path("vehicles")) vehicles.put(vehicle.path("id").asLong(), vehicle);
        var events = result.path("routeProof").path("events");
        if (!events.isArray() || events.isEmpty()) return "RAMP_ROUTE_INVALID";
        for (var event : events) {
            if (!event.path("verified").asBoolean(false)) return "RAMP_ROUTE_INVALID";
            var vehicle = vehicles.get(event.path("reservationVehicleId").asLong());
            if (vehicle == null) return "RAMP_ROUTE_INVALID";
            double vehicleWidth = positive(vehicle, "widthMm");
            double vehicleLength = positive(vehicle, "lengthMm");
            if (vehicleWidth <= 0 || vehicleLength <= 0) return "RAMP_VEHICLE_SPEC_REQUIRED";
            // 차량은 램프를 통과하며 램프 길이가 차량의 최대 전장을 뜻하지 않는다.
            if (vehicleWidth > width) return "RAMP_VEHICLE_LIMIT_EXCEEDED";
        }
        return null;
    }

    // 시연용 가정값과 실제 등록 제원 누락을 구분해 현장에 필요한 안내를 반환한다.
    static String geometryHelp(JsonNode input) {
        for (var deck : input.path("decks")) {
            var layout = deck.path("layoutData");
            if (!layout.path("ramps").isArray() || layout.path("ramps").isEmpty()) {
                return "실측 램프 제원이 없습니다. 갑판의 ramps에 폭·길이·경사·허용하중과 위치를 확인해 등록해 주세요. 시연 가정값은 실제 개방에 사용할 수 없습니다.";
            }
            for (var ramp : layout.path("ramps")) {
                if (ramp.path("physical_verified").isBoolean() && !ramp.path("physical_verified").asBoolean()
                        || ramp.path("source").asString("").contains("ASSUMPTION")) {
                    return "시연용 램프 가정값이 등록되어 있습니다. 실제 램프 제원을 확인한 후 개방해 주세요.";
                }
            }
        }
        return "램프 폭·길이·경사·허용하중과 위치를 확인해 주세요.";
    }

    static String failure(JsonNode input, JsonNode result) {
        var decks = input.path("decks");
        if (!decks.isArray() || decks.size() != 1) return "RAMP_DECK_REQUIRED";
        var layout = decks.get(0).path("layoutData");
        var ramps = layout.path("ramps");
        if (!ramps.isArray() || ramps.size() != 1) return "RAMP_GEOMETRY_REQUIRED";
        var ramp = ramps.get(0);
        // 시연 가정값이나 시각화 전용 제원은 실측 제원으로 취급하지 않는다.
        if (ramp.path("physical_verified").isBoolean() && !ramp.path("physical_verified").asBoolean()
                || ramp.path("source").asString("").contains("ASSUMPTION")
                || layout.path("ramp_visual_status").asString("").contains("VISUAL_ONLY"))
            return "RAMP_GEOMETRY_REQUIRED";
        double width = positive(ramp, "width_mm");
        double length = positive(ramp, "length_mm");
        double capacity = positive(ramp, "max_load_kg");
        double slope = ramp.path("slope_deg").isNumber() ? ramp.path("slope_deg").asDouble() : Double.NaN;
        if (width <= 0 || length <= 0 || capacity <= 0 || !Double.isFinite(slope)
                || slope < 0 || slope >= 90 || !ramp.path("x_center_mm").isNumber()
                || !ramp.path("z_mm").isNumber() || ramp.path("z_mm").asDouble() != 0)
            return "RAMP_GEOMETRY_REQUIRED";
        double center = ramp.path("x_center_mm").asDouble();
        var boundary = layout.path("boundary");
        if (boundary.isArray() && boundary.size() > 0 && boundary.get(0).isArray()
                && boundary.get(0).get(0).asDouble() == -6400) center += 6400;
        var vehicles = new HashMap<Long, JsonNode>();
        for (var vehicle : input.path("fullManifest")) vehicles.put(vehicle.path("id").asLong(), vehicle);
        for (var vehicle : input.path("vehicles")) vehicles.put(vehicle.path("id").asLong(), vehicle);
        var events = result.path("routeProof").path("events");
        if (!events.isArray() || events.isEmpty()) return "RAMP_ROUTE_INVALID";
        for (var event : events) {
            var vehicle = vehicles.get(event.path("reservationVehicleId").asLong());
            if (vehicle == null) return "RAMP_ROUTE_INVALID";
            double vehicleWidth = positive(vehicle, "widthMm");
            double vehicleLength = positive(vehicle, "lengthMm");
            double weight = positive(vehicle, "actualWeightKg");
            if (weight <= 0) weight = positive(vehicle, "weightKg");
            if (vehicleWidth <= 0 || vehicleLength <= 0 || weight <= 0) return "RAMP_VEHICLE_SPEC_REQUIRED";
            if (vehicleWidth > width || vehicleLength > length || weight > capacity)
                return "RAMP_VEHICLE_LIMIT_EXCEEDED";
            // 갑판 경계에서 차량 중심이 통과하는 위치와 차량 폭을 비교한다.
            var points = event.path("waypoints");
            boolean crossing = false;
            JsonNode previous = null;
            if (points.isArray()) for (var point : points) {
                if (!point.path("yMm").isNumber() || !point.path("xMm").isNumber())
                    return "RAMP_ROUTE_INVALID";
                if (previous != null) {
                    double y0 = previous.path("yMm").asDouble();
                    double y1 = point.path("yMm").asDouble();
                    if (y0 != y1 && Math.min(y0, y1) <= 0 && Math.max(y0, y1) >= 0) {
                        double x0 = previous.path("xMm").asDouble();
                        double x1 = point.path("xMm").asDouble();
                        double x = x0 + (x1 - x0) * (-y0 / (y1 - y0));
                        crossing = true;
                        if (Math.abs(x - center) + vehicleWidth / 2 > width / 2)
                            return "RAMP_GATE_PATH_OUTSIDE";
                    }
                }
                previous = point;
            }
            if (!crossing) return "RAMP_ROUTE_INVALID";
        }
        return null;
    }

    private static double positive(JsonNode node, String field) {
        if (!node.path(field).isNumber()) return -1;
        double value = node.path(field).asDouble();
        return Double.isFinite(value) && value > 0 ? value : -1;
    }
}
