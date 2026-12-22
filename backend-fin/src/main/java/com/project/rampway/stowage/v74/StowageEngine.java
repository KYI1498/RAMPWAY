package com.project.rampway.stowage.v74;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.model.PriorityType;
import com.project.rampway.stowage.v74.model.VehicleType;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.BalancePolicy;
import com.project.rampway.stowage.v74.search.PositionCandidateGenerator;

import java.util.*;

/** 가상 직사각형 갑판 전용. 실제 이동 경로 및 복원성 검증 제외. */
public final class StowageEngine {
    private final double positionWeight;
    private final LoadingGroupPolicy groupPolicy;
    private final boolean centerPair;
    private final double longitudinalWeight;
    private final int ordering;
    private final Set<Long> requiredIds;

    public StowageEngine() { this(0.5); }

    public StowageEngine(double positionWeight) { this(positionWeight, false, 0); }

    public StowageEngine(double positionWeight, boolean centerPair, double longitudinalWeight) {
        this(positionWeight, centerPair, longitudinalWeight, LoadingGroupPolicy.DEFAULT);
    }

    public StowageEngine(double positionWeight, boolean centerPair, double longitudinalWeight, LoadingGroupPolicy groupPolicy) {
        this(positionWeight,centerPair,longitudinalWeight,groupPolicy,0,Set.of());
    }
    private StowageEngine(double positionWeight, boolean centerPair, double longitudinalWeight, LoadingGroupPolicy groupPolicy, int ordering, Set<Long> requiredIds) {
        this.ordering=ordering;
        this.requiredIds=Set.copyOf(requiredIds);
        this.groupPolicy = Objects.requireNonNull(groupPolicy);
        if (!Double.isFinite(positionWeight) || positionWeight < 0)
            throw new IllegalArgumentException("Invalid position weight");
        this.positionWeight = positionWeight;
        this.centerPair = centerPair;
        this.longitudinalWeight = longitudinalWeight;
    }

    public StowageEngine withOrdering(int variant) {
        if(variant<0 || variant>3) throw new IllegalArgumentException("Unknown ordering");
        return new StowageEngine(positionWeight,centerPair,longitudinalWeight,groupPolicy,variant,requiredIds);
    }

    public StowageEngine withRequired(Set<Long> ids) {
        return new StowageEngine(positionWeight,centerPair,longitudinalWeight,groupPolicy,ordering,ids);
    }

    public record Vehicle(long id, VehicleType type, PriorityType priority,
                          int length, int width, int height, double kg, int board, int exit) {
        public Vehicle {
            if (height <= 0) throw new IllegalArgumentException("HEIGHT_INPUT_INVALID");
            if (type == null || priority == null || length <= 0 || width <= 0
                    || !Double.isFinite(kg) || kg <= 0 || board < 0 || board >= exit)
                throw new IllegalArgumentException("Invalid vehicle");
        }
    }

    public record Deck(int width, int length, int height, int maneuver, int gap,
                       int wall, double maxKg, List<Integer> widths) {
        public Deck {
            if (width <= 0 || length <= maneuver || maneuver < 0 || height <= 0
                    || gap < 0 || wall < 0 || !Double.isFinite(maxKg) || maxKg <= 0
                    || widths == null || widths.isEmpty() || widths.stream().anyMatch(w -> w == null || w <= 0)
                    || widths.stream().mapToLong(Integer::longValue).sum() + 2L * wall
                    + (widths.size() - 1L) * gap > width)
                throw new IllegalArgumentException("Invalid deck");
            widths = List.copyOf(widths);
        }

        public int lanes() { return widths.size(); }
        public double laneWidth(int lane) { return widths.get(lane); }

        public double x(int lane) {
            double used = widths.stream().mapToLong(Integer::longValue).sum() + (lanes() - 1L) * gap;
            double preceding = widths.subList(0, lane).stream().mapToLong(Integer::longValue).sum();
            return -used / 2 + preceding + (double) lane * gap + laneWidth(lane) / 2;
        }
    }

    public record Placement(Vehicle vehicle, int lane, double x, double z, Integer loadingOrder) {}
    public record Rejection(long id, String reason) {}
    public record Result(List<Placement> placements, List<Rejection> rejected, double kg, double momentKgM) {}

    /** 기존 차량 유지 → 신규 차량 정렬 → 후보 탐색 → 결과 반환. */
    public Result plan(Deck deck, int stop, List<Placement> fixed, List<Vehicle> arrivals) {
        return plan(deck, stop, fixed, arrivals, null);
    }

    /** 구조물 및 차선 중심을 지정하지 않으면 기존 OPEN 동작을 유지한다. */
    public Result plan(Deck deck, int stop, List<Placement> fixed, List<Vehicle> arrivals, DeckGeometry geometry) {
        if (geometry != null) geometry.validateFor(deck);
        List<Placement> placed = new ArrayList<>();
        List<Rejection> rejected = new ArrayList<>();
        Set<Long> ids = new HashSet<>();
        double weight = 0, moment = 0;

        for (Placement p : fixed) {
            Vehicle v = p.vehicle();
            if (v.board() > stop || v.exit() <= stop || !ids.add(v.id())
                    || !groupPolicy.canAdd(placed, v) || !valid(deck, p, placed, geometry) || weight + v.kg() > deck.maxKg())
                throw new IllegalArgumentException("Invalid fixed state: " + v.id());
            placed.add(new Placement(v, p.lane(), p.x(), p.z(), null));
            weight += v.kg();
            moment += moment(p);
        }

        List<Vehicle> sorted = new ArrayList<>(arrivals);
        Comparator<Vehicle> withinStop = switch (ordering) {
            case 1 -> Comparator.comparingInt(Vehicle::height).reversed().thenComparing(Comparator.comparingInt(Vehicle::length).reversed());
            case 2 -> Comparator.comparingInt(Vehicle::length).reversed().thenComparing(Comparator.comparingDouble(Vehicle::kg).reversed());
            case 3 -> Comparator.comparingInt(Vehicle::length).thenComparing(Comparator.comparingInt(Vehicle::height).reversed());
            default -> Comparator.comparingDouble(Vehicle::kg).reversed();
        };
        // The exit order is never weakened; variants only permute equal-exit vehicles.
        sorted.sort(Comparator.comparingInt(Vehicle::exit).reversed()
                .thenComparingInt((Vehicle v) -> requiredIds.contains(v.id()) ? 0 : 1)
                .thenComparing(withinStop).thenComparingLong(Vehicle::id));

        int order = 0;
        int heavyRemaining = (int) sorted.stream().filter(v -> v.type().prefersCenter()).count();
        for (Vehicle v : sorted) {
            int parity = heavyRemaining;
            if (v.type().prefersCenter()) heavyRemaining--;
            if (!ids.add(v.id()) || v.board() != stop)
                throw new IllegalArgumentException("Invalid arrival: " + v.id());
            if (!groupPolicy.canAdd(placed, v)) {
                rejected.add(new Rejection(v.id(), "GROUP_LIMIT"));
                continue;
            }
            if (weight + v.kg() > deck.maxKg()) {
                rejected.add(new Rejection(v.id(), "WEIGHT_LIMIT"));
                continue;
            }
            if (geometry != null && geometry.sternLengthInfeasible(deck, v)) {
                rejected.add(new Rejection(v.id(), "HEIGHT_ZONE_LENGTH_INFEASIBLE"));
                continue;
            }
            Placement best = findBestPlacement(deck, v, placed, moment, order + 1, parity, geometry);
            if (best == null) {
                boolean heightBlocked = geometry != null && !geometry.heightZones().isEmpty()
                        && findBestPlacement(deck, v, placed, moment, order + 1, parity,
                                new DeckGeometry(geometry.laneCenters(), geometry.obstacles())) != null;
                rejected.add(new Rejection(v.id(), heightBlocked ? "HEIGHT_LIMIT" : "NO_FEASIBLE_LANE"));
                continue;
            }
            placed.add(best);
            order++;
            weight += v.kg();
            moment += moment(best);
        }
        return new Result(List.copyOf(placed), List.copyOf(rejected), weight, moment);
    }

    private Placement findBestPlacement(Deck deck, Vehicle vehicle, List<Placement> placed,
                                        double currentMoment, int order, int parity, DeckGeometry geometry) {
        Placement best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (int lane = 0; lane < deck.lanes(); lane++) {
            Placement candidate = createCandidate(deck, vehicle, placed, lane, order, geometry);
            if (candidate == null || !valid(deck, candidate, placed, geometry)) continue;
            double target = BalancePolicy.targetZ(deck);
            double longitudinal = 0;
            for (var p : placed) longitudinal += p.vehicle().kg() * (p.z()-target);
            double low = deck.maneuver()+deck.wall()+vehicle.length()/2.0;
            double high = candidate.z();
            for (double z : PositionCandidateGenerator.generate(low, high, target,
                    target-longitudinal/vehicle.kg(), longitudinalWeight > 0)) {
                var option = new Placement(vehicle,lane,candidate.x(),z,order);
                if (!valid(deck,option,placed,geometry)) continue;
                double score = Math.abs(currentMoment + moment(option)) / (deck.width()/2000.0)
                        + positionWeight * positionPenalty(deck,option)/(deck.width()/2000.0)
                        + longitudinalWeight * Math.abs(longitudinal + vehicle.kg()*(z-target))
                          / ((deck.length()-deck.maneuver())/2.0);
                if (score < bestScore) { best=option; bestScore=score; }
            }
        }
        return best;
    }

    private boolean emptyLane(List<Placement> placed, int lane) {
        return placed.stream().noneMatch(p -> p.lane() == lane);
    }

    private Placement createCandidate(Deck deck, Vehicle v, List<Placement> placed, int lane, int order,
                                      DeckGeometry geometry) {
        double x = geometry == null ? deck.x(lane) : geometry.laneCenters().get(lane);
        double edge = geometry == null ? deck.length() - deck.wall() : geometry.accessibleEnd(deck, x, v.width());
        for (Placement p : placed) {
            if (p.lane() != lane) continue;
            if (v.exit() > p.vehicle().exit()) return null;
            edge = Math.min(edge, p.z() - p.vehicle().length() / 2.0 - deck.gap());
        }
        if (geometry != null) edge=geometry.heightRestrictedEnd(x, v, edge);
        return new Placement(v, lane, x, edge - v.length() / 2.0, order);
    }

    public static double moment(Placement p) { return p.vehicle().kg() * p.x() / 1000.0; }

    /** kg·m: 화물차는 중앙, 승용차는 외곽 선호. */
    static double positionPenalty(Deck deck, Placement p) {
        double distance = Math.abs(p.x()) / 1000.0;
        return p.vehicle().kg() * (p.vehicle().type().prefersCenter()
                ? distance : Math.max(0, deck.width() / 2000.0 - distance));
    }

    double planScore(Deck deck, Result result) {
        return Math.abs(result.momentKgM()) + positionWeight * result.placements().stream()
                .mapToDouble(p -> positionPenalty(deck, p)).sum();
    }

    private boolean valid(Deck d, Placement p, List<Placement> others, DeckGeometry geometry) {
        Vehicle v = p.vehicle();
        if (p.lane() < 0 || p.lane() >= d.lanes() || !Double.isFinite(p.x()) || !Double.isFinite(p.z())
                || Math.abs(p.x() - (geometry == null ? d.x(p.lane()) : geometry.laneCenters().get(p.lane()))) > 1e-6
                || v.width() > d.laneWidth(p.lane())
                || v.height() > d.height() || p.z() - v.length() / 2.0 < d.maneuver() + d.wall()
                || p.z() + v.length() / 2.0 > d.length() - d.wall()) return false;
        if (geometry != null && !geometry.allowsHeight(p)) return false;
        // 장애물을 넘는 직선 차선의 뒤쪽은 주차할 수 없다. 실제 회전 경로 검증은 별도다.
        if (geometry != null && p.z() + v.length() / 2.0 > geometry.accessibleEnd(d, p.x(), v.width())) return false;
        for (Placement q : others) {
            Vehicle w = q.vehicle();
            if (Math.abs(p.x() - q.x()) < (v.width() + w.width()) / 2.0 + d.gap()
                    && Math.abs(p.z() - q.z()) < (v.length() + w.length()) / 2.0 + d.gap()) return false;
            if (p.lane() == q.lane() && ((p.z() > q.z() && v.exit() < w.exit())
                    || (p.z() < q.z() && v.exit() > w.exit()))) return false;
        }
        return true;
    }
}
