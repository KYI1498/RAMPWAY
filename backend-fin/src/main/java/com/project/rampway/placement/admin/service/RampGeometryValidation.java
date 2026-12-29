package com.project.rampway.placement.admin.service;

import java.util.HashMap;
import tools.jackson.databind.JsonNode;

/** 등록된 램프 제원과 재검증된 이동 경로를 비교한다. */
final class RampGeometryValidation {
    private RampGeometryValidation() {}

    // 시연에서는 실측 제원이 있으면 동일한 물리 검증을 사용하고, 없으면 등록된 가정 치수만 비교한다.
    // 가정 치수 통과는 경사·허용하중·실제 게이트 검증 완료를 뜻하지 않는다.
    static String demoFailure(JsonNode input, JsonNode result) {
        var decks = input.path("decks");
        if (!decks.isArray() || decks.size() != 1) return "RAMP_DECK_REQUIRED";
        var layout = decks.get(0).path("layoutData");
        var ramps = layout.path("ramps");
        if (ramps.isArray() && ramps.size() == 1
                && ramps.get(0).path("physical_verified").asBoolean(false)) {
            String physical = physicalFailure(input);
            return physical != null ? physical : routeFailure(input, result);
        }
        var assumption = layout.path("demo_ramp_assumption");
        double width = positive(assumption, "width_mm");
        double length = positive(assumption, "length_mm");
        // 시연 모드의 공통 가정값이며 DB의 실측 제원을 변경하지 않는다.
        if (width <= 0 || length <= 0) {
            width = 5800;
            length = 4600;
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



    // Opening checks the registered ramp. Vehicle crossings are checked at transit time.
    static String openFailure(JsonNode input) {
        return geometryFailure(input);
    }

    /** Geometry is independent of slope, capacity and physical certification. */
    static String geometryFailure(JsonNode input) {
        var decks = input.path("decks");
        if (!decks.isArray() || decks.size() != 1) return "RAMP_DECK_REQUIRED";
        var layout = decks.get(0).path("layoutData");
        var ramps = layout.path("ramps");
        if (!ramps.isArray() || ramps.size() != 1) return "RAMP_GEOMETRY_REQUIRED";
        var r = ramps.get(0);
        if (!"BOW_RAMP".equals(r.path("id").asString("")) || positive(r, "width_mm") <= 0
                || positive(r, "length_mm") <= 0 || !r.path("x_center_mm").isNumber()
                || !Double.isFinite(r.path("x_center_mm").asDouble())
                || !r.path("z_mm").isNumber() || r.path("z_mm").asDouble() != 0)
            return "RAMP_GEOMETRY_REQUIRED";
        return null;
    }

    static String failure(JsonNode input, JsonNode result) {
        String physical = physicalFailure(input);
        return physical != null ? physical : routeFailure(input, result);
    }

    /** Physical opening/operation remains separately certified. */
    static String physicalFailure(JsonNode input) {
        String geometry=geometryFailure(input);
        if(geometry!=null) return geometry;
        var layout=input.path("decks").get(0).path("layoutData");
        var r=layout.path("ramps").get(0);
        double slope=r.path("slope_deg").isNumber() ? r.path("slope_deg").asDouble() : Double.NaN;
        if (!r.path("physical_verified").asBoolean(false) || !Double.isFinite(slope)
                || slope < 0 || slope >= 90 || positive(r,"max_load_kg") <= 0
                || r.path("source").asString("").contains("ASSUMPTION")
                || layout.path("ramp_visual_status").asString("").contains("VISUAL_ONLY"))
            return "RAMP_PHYSICAL_VERIFICATION_UNAVAILABLE";
        return null;
    }

    // 모든 항차에 동일한 등록 형상과 경로 검증을 적용한다.
    static String routeFailure(JsonNode input, JsonNode result) {
        String geometry = geometryFailure(input);
        if (geometry != null) return geometry;
        var decks = input.path("decks");
        if (!decks.isArray() || decks.size() != 1) return "RAMP_DECK_REQUIRED";
        var layout = decks.get(0).path("layoutData");
        var ramps = layout.path("ramps");
        if (!ramps.isArray() || ramps.size() != 1) return "RAMP_GEOMETRY_REQUIRED";
        var registered = ramps.get(0);
        double width = positive(registered, "width_mm");
        double length = positive(registered, "length_mm");
        if (width <= 0 || length <= 0) return "RAMP_GEOMETRY_REQUIRED";
        String gateFailure = registeredGateFailure(layout, registered, result, width);
        if (gateFailure != null) return gateFailure;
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

    static String geometryHelp(JsonNode input) {
        if ("RAMP_DECK_REQUIRED".equals(geometryFailure(input)))
            return "램프 검증에 사용할 활성 갑판 1개를 확인해 주세요.";
        if (geometryFailure(input) != null)
            return "등록된 BOW_RAMP의 위치(x_center_mm, z_mm), 폭(width_mm), 길이(length_mm)을 확인해 주세요.";
        return "램프 기하 제원은 등록되어 있습니다. 물리 인증 상태는 별도로 확인해 주세요.";
    }

    // Registered width is checked at the recorded crossing, even for a demo.
    // Missing physical certification remains unverified.
    // Test the axis-aligned swept footprint over the ramp overlap.
    static String checkGate(JsonNode layout, JsonNode ramp, JsonNode event,
                            double vehicleWidth, double vehicleLength, double width, double length) {
        if ("CUBIC_RAMP_SWEEP_V1".equals(event.path("transitCurvePolicy").asString()))
            return com.project.rampway.stowage.v74.RampCurveTransit.validateEvent(event,layout,width,length);
        if (!ramp.path("x_center_mm").isNumber() || !ramp.path("z_mm").isNumber()
                || ramp.path("z_mm").asDouble() != 0) return "RAMP_GEOMETRY_REQUIRED";
        if (!(vehicleWidth > 0 && vehicleLength > 0 && width > 0 && length > 0)
                || !Double.isFinite(vehicleWidth + vehicleLength + width + length))
            return "RAMP_VEHICLE_SPEC_REQUIRED";
        if (vehicleWidth > width) return "RAMP_VEHICLE_LIMIT_EXCEEDED";
        if (event.path("rotationDeg").asInt(0) != 0) return "RAMP_ROUTE_INVALID";
        double center = ramp.path("x_center_mm").asDouble();
        var boundary = layout.path("boundary");
        if (boundary.isArray() && !boundary.isEmpty() && boundary.get(0).isArray()
                && boundary.get(0).size() > 0 && boundary.get(0).get(0).asDouble() == -6400) center += 6400;
        var points = event.path("waypoints");
        if (!points.isArray() || points.size() < 2) return "RAMP_ROUTE_INVALID";
        boolean crossing = false;
        double halfL = vehicleLength / 2, halfW = vehicleWidth / 2;
        JsonNode previous = null;
        for (var point : points) {
            if (!point.path("xMm").isNumber() || !point.path("yMm").isNumber()) return "RAMP_ROUTE_INVALID";
            double x1 = point.path("xMm").asDouble(), y1 = point.path("yMm").asDouble();
            if (!Double.isFinite(x1) || !Double.isFinite(y1)) return "RAMP_ROUTE_INVALID";
            if (previous != null) {
                double x0 = previous.path("xMm").asDouble(), y0 = previous.path("yMm").asDouble();
                if (y0 != y1 && Math.min(y0, y1) <= 0 && Math.max(y0, y1) >= 0) crossing = true;
                double low = -length - halfL, high = halfL;
                if (Math.max(y0, y1) >= low && Math.min(y0, y1) <= high) {
                    double t0 = 0, t1 = 1;
                    if (y0 != y1) {
                        double a = (low - y0) / (y1 - y0), b = (high - y0) / (y1 - y0);
                        t0 = Math.max(0, Math.min(a, b)); t1 = Math.min(1, Math.max(a, b));
                    }
                    double a = x0 + (x1 - x0) * t0, b = x0 + (x1 - x0) * t1;
                    if (Math.min(a, b) - halfW < center - width / 2
                            || Math.max(a, b) + halfW > center + width / 2) return "RAMP_GATE_PATH_OUTSIDE";
                }
            }
            previous = point;
        }
        return crossing ? null : "RAMP_ROUTE_INVALID";
    }

    // Diagnostics describe the recorded path, without changing or approving it.
    static java.util.Map<String, Object> gateDiagnostic(JsonNode layout, JsonNode ramp, JsonNode event,
                                                        double vehicleWidth, double vehicleLength) {
        var out = new java.util.LinkedHashMap<String, Object>();
        double center = ramp.path("x_center_mm").asDouble(Double.NaN);
        var boundary = layout.path("boundary");
        if (boundary.isArray() && !boundary.isEmpty() && boundary.get(0).isArray()
                && boundary.get(0).size() > 0 && boundary.get(0).get(0).asDouble() == -6400) center += 6400;
        double width = positive(ramp, "width_mm"), length = positive(ramp, "length_mm");
        if (!Double.isFinite(center) || width <= 0 || length <= 0) return out;
        out.put("rampLeftXmm", center - width / 2);
        out.put("rampRightXmm", center + width / 2);
        double left = Double.POSITIVE_INFINITY, right = Double.NEGATIVE_INFINITY;
        JsonNode previous = null;
        for (var point : event.path("waypoints")) {
            if (!point.path("xMm").isNumber() || !point.path("yMm").isNumber()) break;
            double x1 = point.path("xMm").asDouble(), y1 = point.path("yMm").asDouble();
            if (!Double.isFinite(x1) || !Double.isFinite(y1)) break;
            if (previous != null) {
                double x0 = previous.path("xMm").asDouble(), y0 = previous.path("yMm").asDouble();
                if (y0 != y1 && Math.min(y0, y1) <= 0 && Math.max(y0, y1) >= 0)
                    out.put("crossingCenterXmm", x0 + (x1 - x0) * (-y0 / (y1 - y0)));
                double low = -length - vehicleLength / 2, high = vehicleLength / 2;
                if (Math.max(y0, y1) >= low && Math.min(y0, y1) <= high) {
                    double t0 = 0, t1 = 1;
                    if (y0 != y1) {
                        double a = (low - y0) / (y1 - y0), b = (high - y0) / (y1 - y0);
                        t0 = Math.max(0, Math.min(a, b)); t1 = Math.min(1, Math.max(a, b));
                    }
                    double a = x0 + (x1 - x0) * t0, b = x0 + (x1 - x0) * t1;
                    left = Math.min(left, Math.min(a, b) - vehicleWidth / 2);
                    right = Math.max(right, Math.max(a, b) + vehicleWidth / 2);
                }
            }
            previous = point;
        }
        if (Double.isFinite(left) && Double.isFinite(right)) {
            out.put("sweptLeftXmm", left); out.put("sweptRightXmm", right);
            out.put("footprintOutside", left < center - width / 2 || right > center + width / 2);
        }
        return out;
    }

    private static String registeredGateFailure(JsonNode layout, JsonNode ramp, JsonNode result, double width) {
        var events = result.path("routeProof").path("events");
        if (!events.isArray() || events.isEmpty()) return "RAMP_ROUTE_INVALID";
        for (var event : events) {
            String failure = checkGate(layout, ramp, event, positive(event, "widthMm"),
                    positive(event, "lengthMm"), width, positive(ramp, "length_mm"));
            if (failure != null) return failure;
        }
        return null;
    }

    private static double positive(JsonNode node, String field) {
        if (!node.path(field).isNumber()) return -1;
        double value = node.path(field).asDouble();
        return Double.isFinite(value) && value > 0 ? value : -1;
    }
}
