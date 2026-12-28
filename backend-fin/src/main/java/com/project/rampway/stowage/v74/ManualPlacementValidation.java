package com.project.rampway.stowage.v74;

import java.util.*;
import tools.jackson.databind.JsonNode;

/** Conservative validation of an explicitly ordered, manually edited first-stop layout. */
final class ManualPlacementValidation {
    private ManualPlacementValidation() {}

    static String validate(long deckId, double maxKg, List<StowageEngine.Vehicle> manifest, JsonNode rows) {
        return validate(deckId, maxKg, manifest, rows, new ArrayList<>());
    }

    static String validate(long deckId, double maxKg, List<StowageEngine.Vehicle> manifest, JsonNode rows,
                           List<FreeSpaceAccess.Proof> verifiedPaths) {
        // 경로 전체가 검증된 경우에만 호출자에게 증명을 전달한다.
        var paths = new ArrayList<FreeSpaceAccess.Proof>();
        try {
            var expected = new HashMap<Long, StowageEngine.Vehicle>();
            for (var v : manifest) if (v.board() == 0) expected.put(v.id(), v);
            if (!rows.isArray() || rows.isEmpty() || rows.size() > expected.size()) return "INVALID_VEHICLE_SET";
            var ordered = new TreeMap<Integer, ZonePlan.Car>();
            var ids = new HashSet<Long>();
            double kg = 0;
            for (var row : rows) {
                long id = row.path("reservationVehicleId").asLong(-1);
                var v = expected.get(id);
                if (v == null || !ids.add(id) || row.path("vesselDeckId").asLong(
                        row.path("deckId").asLong(-1)) != deckId
                        || !row.path("xMm").isNumber() || !row.path("yMm").isNumber()
                        || row.path("rotationDeg").asInt(-1) != 0)
                    return "INVALID_PLACEMENT";
                double x = row.path("xMm").asDouble() - 6400;
                double z = row.path("yMm").asDouble();
                int order = row.path("loadingOrder").asInt(-1);
                if (!Double.isFinite(x) || !Double.isFinite(z) || order < 1
                        || ordered.containsKey(order)) return "INVALID_LOADING_ORDER";
                var car = new ZonePlan.Car(v, x, z, 0, List.of());
                if (car.left() < -5800 || car.right() > 5800 || car.lo() < 6600
                        || car.hi() > 49600 || v.height() > 4500
                        || (v.height() > HeightZoneProfile.JOB.coveredMaxHeightMm && car.hi() > HeightZoneProfile.JOB.heightBoundaryMm)
                        || (car.left() < 1400 && car.right() > -1400 && car.hi() > 41900))
                    return "BOUNDARY_HEIGHT_OR_CASING";
                for (var other : ordered.values())
                    if (ZoneReplay.gap(car, other) < 600) return "VEHICLE_CLEARANCE";
                ordered.put(order, car);
                kg += v.kg();
            }
            if (!Double.isFinite(maxKg) || maxKg <= 0 || kg > Math.min(175277, maxKg) || !LoadingGroupPolicy.DEFAULT.allows(
                    ordered.values().stream().map(ZonePlan.Car::v).toList()))
                return "WEIGHT_OR_GROUP";
            var active = new ArrayList<ZonePlan.Car>();
            var gate = FreeSpaceAccess.Gate.defaultGate();
            int sequence = 0;
            for (var car : ordered.values()) {
                var proof = FreeSpaceAccess.plan(0, sequence, true, car, gate, active, 5000, 30000).proof();
                if (proof == null) return "BOARDING_PATH_UNVERIFIED:" + car.v().id();
                FreeSpaceVerifier.verify(proof, 0, sequence++, true, car, gate, active);
                paths.add(proof);
                active.add(car);
            }
            var unloading = new ArrayList<>(active);
            unloading.sort(Comparator.comparingInt((ZonePlan.Car c) -> c.v().exit())
                    .thenComparing(Comparator.comparingInt((ZonePlan.Car c) ->
                            ordered.entrySet().stream().filter(e -> e.getValue().equals(c))
                                    .findFirst().orElseThrow().getKey()).reversed()));
            for (var car : unloading) {
                var proof = FreeSpaceAccess.plan(car.v().exit(), sequence, false, car, gate,
                        active, 5000, 30000).proof();
                if (proof == null) return "UNLOADING_PATH_UNVERIFIED:" + car.v().id();
                FreeSpaceVerifier.verify(proof, car.v().exit(), sequence++, false, car, gate, active);
                paths.add(proof);
                active.remove(car);
            }
            verifiedPaths.addAll(paths);
            return null;
        } catch (IllegalArgumentException | IllegalStateException ex) {
            return "MANUAL_VALIDATION_FAILED";
        }
    }
}
