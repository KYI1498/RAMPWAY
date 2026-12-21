package com.project.rampway.stowage.v74;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/** 차선 중심과 고정 구조물. 주차 금지 영역과 실제 주행 경로 검증은 별개다. */
public record DeckGeometry(List<Double> laneCenters, List<DeckObstacle> obstacles, List<HeightZone> heightZones) {
    /** Explicit height-off geometry retained for historical comparisons. */
    public DeckGeometry(List<Double> laneCenters, List<DeckObstacle> obstacles) {
        this(laneCenters, obstacles, List.of());
    }
    public DeckGeometry {
        laneCenters = List.copyOf(Objects.requireNonNull(laneCenters));
        obstacles = List.copyOf(Objects.requireNonNull(obstacles));
        heightZones = List.copyOf(Objects.requireNonNull(heightZones));
    }
    public static DeckGeometry centered(StowageEngine.Deck deck, List<DeckObstacle> obstacles) {
        var centers = new ArrayList<Double>();
        for (int i = 0; i < deck.lanes(); i++) centers.add(deck.x(i));
        return new DeckGeometry(centers, obstacles);
    }
    public void validateFor(StowageEngine.Deck deck) {
        V671Layout.validateDeck(deck);
        if (laneCenters.size() != deck.lanes()) throw new IllegalArgumentException("Lane count mismatch");
        for (int i = 0; i < laneCenters.size(); i++) {
            double x = laneCenters.get(i);
            if (!Double.isFinite(x) || Math.abs(x) + deck.laneWidth(i) / 2.0 > deck.width() / 2.0 - deck.wall())
                throw new IllegalArgumentException("Lane outside deck");
            if (i > 0 && x - laneCenters.get(i - 1) < (deck.laneWidth(i - 1) + deck.laneWidth(i)) / 2.0 + deck.gap())
                throw new IllegalArgumentException("Lane clearance");
        }
        var zoneIds = new java.util.HashSet<String>();
        for (var zone : heightZones) {
            if (!zoneIds.add(zone.id()) || zone.minX() < -deck.width()/2.0 || zone.maxX() > deck.width()/2.0
                    || zone.minZ() < 0 || zone.maxZ() > deck.length())
                throw new IllegalArgumentException("Invalid or duplicate height zone");
        }
        var ids = new java.util.HashSet<String>();
        for (var obstacle : obstacles) {
            if (!ids.add(obstacle.id())) throw new IllegalArgumentException("Duplicate obstacle ID");
            var p = obstacle.physical();
            if (p.minX() < -deck.width() / 2.0 || p.maxX() > deck.width() / 2.0
                    || p.minZ() < deck.maneuver() || p.maxZ() > deck.length())
                throw new IllegalArgumentException("Obstacle outside deck");
        }
    }
    /** 겹치는 금지 사각형을 한 번만 계산한 명목 제한 면적. */
    public double noParkingUnionArea(StowageEngine.Deck deck) {
        validateFor(deck);
        var rectangles = obstacles.stream().map(o -> o.noParking(deck)).toList();
        var xs = new TreeSet<Double>();
        for (var r : rectangles) { xs.add(r.minX()); xs.add(r.maxX()); }
        var points = new ArrayList<>(xs);
        double area = 0;
        for (int i = 1; i < points.size(); i++) {
            double left = points.get(i - 1), right = points.get(i);
            var intervals = rectangles.stream().filter(r -> r.minX() < right && r.maxX() > left)
                    .sorted(java.util.Comparator.comparingDouble(DeckObstacle.Rectangle::minZ)).toList();
            double start = 0, end = 0, covered = 0; boolean first = true;
            for (var r : intervals) {
                if (first) { start = r.minZ(); end = r.maxZ(); first = false; }
                else if (r.minZ() <= end) end = Math.max(end, r.maxZ());
                else { covered += end - start; start = r.minZ(); end = r.maxZ(); }
            }
            if (!first) covered += end - start;
            area += (right - left) * covered;
        }
        return area / 1_000_000.0;
    }
    /** Every overlapping zone applies; touching an edge does not overlap. */
    public boolean allowsHeight(StowageEngine.Placement p) {
        var v = p.vehicle();
        for (var zone : heightZones)
            if (zone.overlaps(p.x(), p.z(), v.width(), v.length()) && v.height() > zone.maxVehicleHeightMm()) return false;
        return true;
    }
    /** Move a candidate's rear edge ahead of any height zone it would intersect. */
    public double heightRestrictedEnd(double x, StowageEngine.Vehicle v, double end) {
        double current=end;
        boolean changed;
        do {
            changed=false;
            for (var zone : heightZones) {
                if (v.height()>zone.maxVehicleHeightMm() && x-v.width()/2.0<zone.maxX()
                        && x+v.width()/2.0>zone.minX() && current-v.length()<zone.maxZ()
                        && current>zone.minZ()) {
                    current=zone.minZ(); changed=true;
                }
            }
        } while(changed);
        return current;
    }
    /** A tall vehicle is provably too long only for a full-width zone reaching the stern. */
    public boolean sternLengthInfeasible(StowageEngine.Deck deck, StowageEngine.Vehicle v) {
        return heightZones.stream().anyMatch(z -> v.height()>z.maxVehicleHeightMm()
                && z.minX()<=-deck.width()/2.0 && z.maxX()>=deck.width()/2.0
                && z.maxZ()>=deck.length() && v.length()>z.minZ()-(deck.maneuver()+deck.wall()));
    }
    /** 현재 직진 차선 모델에서 차량 외곽이 도달할 수 있는 최대 Z. */
    public double accessibleEnd(StowageEngine.Deck deck, double x, double vehicleWidth) {
        double end = deck.length() - deck.wall();
        for (var obstacle : obstacles) {
            var r = obstacle.noParking(deck);
            if (x - vehicleWidth / 2.0 < r.maxX() && x + vehicleWidth / 2.0 > r.minX())
                end = Math.min(end, r.minZ());
        }
        return end;
    }
}
