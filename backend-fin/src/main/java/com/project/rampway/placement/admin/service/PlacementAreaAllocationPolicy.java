package com.project.rampway.placement.admin.service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import tools.jackson.databind.JsonNode;

/** Checks logical priority-area budgets over each route segment without altering engine poses. */
final class PlacementAreaAllocationPolicy {
    private static final String WHITELIST = "WHITELIST";
    private static final String RESIDENT = "ISLAND_RESIDENT";
    private static final String GENERAL = "GENERAL";
    private static final BigDecimal WHITELIST_SHARE = new BigDecimal("0.10");
    private static final BigDecimal RESIDENT_SHARE = new BigDecimal("0.20");
    private static final BigDecimal GENERAL_SHARE = new BigDecimal("0.70");

    private PlacementAreaAllocationPolicy() {}

    record Violation(int segmentOrder, String pool) {}

    static Violation check(JsonNode input, JsonNode placements) {
        long usableArea = 0;
        for (JsonNode deck : input.path("decks")) {
            long area = deck.path("usableVehicleAreaMm2").asLong(0);
            if (area <= 0) return new Violation(input.path("currentStopOrder").asInt(), "DECK_AREA");
            usableArea = Math.addExact(usableArea, area);
        }
        if (usableArea <= 0 || !input.path("fullManifest").isArray() || !placements.isArray())
            return new Violation(input.path("currentStopOrder").asInt(), "INPUT");

        int current = input.path("currentStopOrder").asInt(-1);
        Map<Long, JsonNode> manifest = new HashMap<>();
        Set<Long> placed = new HashSet<>();
        for (JsonNode row : input.path("fullManifest")) manifest.put(row.path("id").asLong(), row);
        for (JsonNode row : placements) {
            long id = row.path("reservationVehicleId").asLong(-1);
            if (id <= 0 || !manifest.containsKey(id) || !placed.add(id))
                return new Violation(current, "VEHICLE_SET");
        }

        int last = current;
        for (JsonNode row : input.path("route")) last = Math.max(last, row.path("stopOrder").asInt(current));
        BigDecimal area = BigDecimal.valueOf(usableArea);
        BigDecimal whiteQuota = area.multiply(WHITELIST_SHARE);
        BigDecimal residentQuota = area.multiply(RESIDENT_SHARE);
        BigDecimal generalQuota = area.multiply(GENERAL_SHARE);
        for (int segment = current; segment < last; segment++) {
            BigDecimal white = BigDecimal.ZERO;
            BigDecimal resident = BigDecimal.ZERO;
            BigDecimal general = BigDecimal.ZERO;
            for (JsonNode vehicle : manifest.values()) {
                int board = vehicle.path("boardingStopOrder").asInt(Integer.MAX_VALUE);
                int alight = vehicle.path("alightingStopOrder").asInt(Integer.MIN_VALUE);
                if (board > segment || alight <= segment) continue;
                // Current input is fixed by this plan request. Future confirmed bookings remain protected;
                // current arrivals and retained loaded vehicles count only when the candidate contains them.
                if (board <= current && !placed.contains(vehicle.path("id").asLong())) continue;
                BigDecimal footprint = BigDecimal.valueOf(vehicle.path("lengthMm").asLong(0))
                        .multiply(BigDecimal.valueOf(vehicle.path("widthMm").asLong(0)));
                switch (vehicle.path("allocatedSpacePool").asString("")) {
                    case WHITELIST -> white = white.add(footprint);
                    case RESIDENT -> resident = resident.add(footprint);
                    case GENERAL -> general = general.add(footprint);
                    default -> { return new Violation(segment, "UNASSIGNED"); }
                }
            }
            if (white.compareTo(whiteQuota) > 0) return new Violation(segment, WHITELIST);
            if (resident.compareTo(residentQuota) > 0) return new Violation(segment, RESIDENT);
            BigDecimal availableGeneral = generalQuota;
            // Only the current stop releases its unused field whitelist allocation when its plan is requested.
            if (segment == current) availableGeneral = availableGeneral.add(whiteQuota.subtract(white).max(BigDecimal.ZERO));
            if (general.compareTo(availableGeneral) > 0) return new Violation(segment, GENERAL);
        }
        return null;
    }
}
