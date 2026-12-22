package com.project.rampway.stowage.v74.validation;

import com.project.rampway.stowage.v74.search.DynamicPlanner;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.DeckObstacle;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.*;

import java.util.*;

/** 엔진과 별도로 결과의 정적 제약을 검사한다. */
public final class PlacementValidator {
    private final LoadingGroupPolicy groupPolicy;
    public PlacementValidator() { this(LoadingGroupPolicy.DEFAULT); }
    public PlacementValidator(LoadingGroupPolicy groupPolicy) { this.groupPolicy = Objects.requireNonNull(groupPolicy); }
    public void validate(DynamicPlanner.Plan plan, int stop, List<StowageEngine.Placement> fixed,
                         List<StowageEngine.Vehicle> arrivals) {
        validate(plan, stop, fixed, arrivals, null);
    }
    public void validate(DynamicPlanner.Plan plan, int stop, List<StowageEngine.Placement> fixed,
                         List<StowageEngine.Vehicle> arrivals, DeckGeometry geometry) {
        var d = plan.deck();
        if (geometry != null) geometry.validateFor(d); var r = plan.result();
        var expected = new HashMap<Long, StowageEngine.Vehicle>();
        for (var p : fixed) require(expected.put(p.vehicle().id(), p.vehicle()) == null, "Duplicate input");
        for (var v : arrivals) require(v.board() == stop && expected.put(v.id(), v) == null, "Invalid input");
        var seen = new HashSet<Long>();
        double kg = 0, moment = 0;
        var ps = r.placements();
        for (int i = 0; i < ps.size(); i++) {
            var p = ps.get(i); var v = p.vehicle();
            require(v.equals(expected.get(v.id())) && seen.add(v.id()), "Unknown or duplicate vehicle");
            require(v.board() <= stop && v.exit() > stop, "Stop order");
            require(p.lane() >= 0 && p.lane() < d.lanes(), "Lane");
            require(Double.isFinite(p.x()) && Double.isFinite(p.z()) && Math.abs(p.x()-(geometry == null ? d.x(p.lane()) : geometry.laneCenters().get(p.lane()))) < 1e-6, "Coordinates");
            require(v.width() <= d.laneWidth(p.lane()) && v.height() <= d.height(), "Dimensions");
            require(Math.abs(p.x()) + v.width()/2.0 <= d.width()/2.0-d.wall(), "Side boundary");
            require(p.z()-v.length()/2.0 >= d.maneuver()+d.wall() && p.z()+v.length()/2.0 <= d.length()-d.wall(), "Z boundary");
            if (geometry != null) {
                for (var zone : geometry.heightZones()) {
                    boolean overlap = p.x()-v.width()/2.0 < zone.maxX() && p.x()+v.width()/2.0 > zone.minX()
                            && p.z()-v.length()/2.0 < zone.maxZ() && p.z()+v.length()/2.0 > zone.minZ();
                    require(!overlap || v.height() <= zone.maxVehicleHeightMm(), "HEIGHT_LIMIT: " + zone.id());
                }
            }
            // 엔진의 접근 가능 경계 계산과 별도로 사각형과 직선 접근을 검사한다.
            if (geometry != null) {
                for (var obstacle : geometry.obstacles()) {
                    var zone = obstacle.noParking(d);
                    boolean overlapX = p.x() - v.width()/2.0 < zone.maxX()
                            && p.x() + v.width()/2.0 > zone.minX();
                    require(!overlapsNoParking(p, zone), "Obstacle clearance");
                    require(!overlapX || p.z() + v.length()/2.0 <= zone.minZ(), "No straight access");
                }
            }
            kg += v.kg(); moment += v.kg()*p.x()/1000.0;
            for (int j = 0; j < i; j++) {
                var q = ps.get(j); var w = q.vehicle();
                double dx = Math.abs(p.x()-q.x())-(v.width()+w.width())/2.0;
                double dz = Math.abs(p.z()-q.z())-(v.length()+w.length())/2.0;
                require(dx >= d.gap() || dz >= d.gap(), "Clearance");
                if (p.lane() == q.lane()) require((p.z()-q.z())*(v.exit()-w.exit()) >= 0, "Exit order");
            }
        }
        require(groupPolicy.allows(ps.stream().map(StowageEngine.Placement::vehicle).toList()), "Group limit");
        for (var p : fixed) require(ps.stream().anyMatch(q -> q.vehicle().equals(p.vehicle()) && q.lane()==p.lane() && q.x()==p.x() && q.z()==p.z()), "Fixed moved");
        for (var rejection : r.rejected()) require(expected.containsKey(rejection.id()) && seen.add(rejection.id()), "Invalid rejection");
        require(seen.size()==expected.size(), "Missing vehicle");
        require(kg <= d.maxKg() && Math.abs(kg-r.kg()) < 1e-6 && Math.abs(moment-r.momentKgM()) < 1e-6, "Weight or moment");
    }
    static boolean overlapsNoParking(StowageEngine.Placement placement, DeckObstacle.Rectangle zone) {
        var vehicle = placement.vehicle();
        return placement.x() - vehicle.width()/2.0 < zone.maxX()
                && placement.x() + vehicle.width()/2.0 > zone.minX()
                && placement.z() - vehicle.length()/2.0 < zone.maxZ()
                && placement.z() + vehicle.length()/2.0 > zone.minZ();
    }
    private void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
