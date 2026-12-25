package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/** Deterministic root-only search. All poses are proposals for vehicles not yet loaded. */
public final class RootLayoutSearch {
    public record Result(Schedule schedule, FreeSpaceVoyage.Replay proof, int expanded, int checked,
                         int trials, String searchPhase, List<TrialDiagnostic> trialDiagnostics) {}
    public record VehiclePose(long vehicleId,double xMm,double zMm,int lengthMm,int widthMm,int heightMm,
                              double weightKg,int board,int exit,int lane) { }
    public record GapConflict(long vehicleId,double measuredGapMm,double requiredGapMm,double shortfallMm) { }
    public record CandidateConflict(int candidateIndex,double xMm,double zMm,List<GapConflict> conflicts) { }
    public record TrialDiagnostic(int trialIndex,List<Long> vehicleOrder,int placedVehicleCount, Long failedVehicleId,
                                  String stopReason, int candidateCount, int clearanceRejected,
                                  List<VehiclePose> placedCars,List<CandidateConflict> failedCandidates) { }
    private record Node(List<Car> cars, double mx, double mz, double sx2, double sz2,
                        double rank, String key) {}
    private static final int WIDTH = 512;
    private static final int REPLAYS = 64;
    private static final long BEAM_TIME_BUDGET_NS = 20_000_000_000L;
    private static final int BEAM_EXPANSION_LIMIT = 10_000_000;
    private static final long PACK_TIME_BUDGET_NS = 8_000_000_000L;
    private static final int PACK_EXPANSION_LIMIT = 350_000;
    private static final int PACK_REPLAY_LIMIT = 64;

    private RootLayoutSearch() {}

    private static List<Car> poses(Grid grid, Vehicle v) {
        var result = new LinkedHashSet<Car>(LegPlanner.choices(grid, v, List.of(), null, 28100));
        var zs = new TreeSet<Double>();
        zs.add(28100d);
        zs.add(30000d);
        for (int z = 9330; z <= 49600; z += 3030) zs.add((double) z);
        for (var lane : grid.all()) if (lane.width() >= v.width()) {
            for (double z : zs) {
                try {
                    var c = car(grid, v, lane.x(), z, grid.all().indexOf(lane));
                    ZoneReplay.parked(c, grid);
                    result.add(c);
                } catch (IllegalArgumentException ignored) { }
            }
        }
        return List.copyOf(result);
    }

    private static String vehicleClass(Vehicle v) {
        return v.type()+"/"+v.priority()+"/"+v.length()+"/"+v.width()+"/"+v.height()
                +"/"+v.kg()+"/"+v.board()+"/"+v.exit();
    }

    private static String signature(List<Car> cars) {
        // Interchanging physically identical vehicles produces the same search state.
        return cars.stream().map(c -> vehicleClass(c.v())+"@"+c.x()+"/"+c.z())
                .sorted().reduce("", (a,b) -> a+";"+b);
    }

    private static double compact(Node n) {
        if (n.cars().isEmpty()) return 0;
        double x=0,z=0;
        for (var c:n.cars()) { x+=c.x()/1000; z+=(c.z()-28100)/1000; }
        return Math.max(0,n.sx2()+n.sz2()-(x*x+z*z)/n.cars().size());
    }

    private static double ew(double mx,double mz) {
        return Math.hypot(mx/6.4,mz/22.1)/175277;
    }

    private static Node extend(Node n, Car c, int mode) {
        var cs=new ArrayList<>(n.cars()); cs.add(c);
        double x=c.x()/1000, z=(c.z()-28100)/1000;
        double mx=n.mx()+c.v().kg()*x, mz=n.mz()+c.v().kg()*z;
        double sx=n.sx2()+x*x, sz=n.sz2()+z*z, sumX=0,sumZ=0;
        int risk=0;
        for(var a:cs) {
            sumX+=a.x()/1000; sumZ+=(a.z()-28100)/1000;
            for(var b:cs) if(a!=b && a.v().board()<b.v().exit()
                    && b.v().exit()>a.v().exit()
                    && Math.abs(a.x()-b.x())-(a.v().width()+b.v().width())/2d<600
                    && b.hi()+600<=a.lo()) risk++;
        }
        double spread=Math.max(0,sx+sz-(sumX*sumX+sumZ*sumZ)/cs.size());
        double rank=ew(mx,mz) + (mode==0 ? 0.000015 : 0.00015)*spread/cs.size()
                + risk*0.001;
        return new Node(List.copyOf(cs),mx,mz,sx,sz,rank,signature(cs));
    }

    private static boolean compatible(Car a, Car b) {
        return a.v().board()>=b.v().exit() || b.v().board()>=a.v().exit()
                || ZoneReplay.gap(a,b)>=600;
    }

    private static boolean allowed(List<Car> cs) {
        // The final replay independently checks every stop, group, mass and path.
        var stops=new TreeSet<Integer>();
        for(var c:cs) {stops.add(c.v().board()); stops.add(c.v().exit());}
        for(int stop:stops) {
            var active=cs.stream().filter(c->c.v().board()<=stop && stop<c.v().exit())
                    .map(Car::v).toList();
            if(!LoadingGroupPolicy.DEFAULT.allows(active)
                    || active.stream().mapToDouble(Vehicle::kg).sum()>175277) return false;
        }
        return true;
    }

    private static List<VehiclePose> posesOf(List<Car> cars) {
        return cars.stream().map(c->new VehiclePose(c.v().id(),c.x(),c.z(),c.v().length(),c.v().width(),
                c.v().height(),c.v().kg(),c.v().board(),c.v().exit(),c.originalLane())).toList();
    }

    private static List<CandidateConflict> conflictsOf(List<Car> candidates,List<Car> placed) {
        var result=new ArrayList<CandidateConflict>();
        for(int i=0;i<candidates.size();i++) {
            var candidate=candidates.get(i);var conflicts=new ArrayList<GapConflict>();
            for(var existing:placed) {
                boolean overlapsVoyage=candidate.v().board()<existing.v().exit()
                        && existing.v().board()<candidate.v().exit();
                if(!overlapsVoyage)continue;
                double gap=ZoneReplay.gap(candidate,existing);
                if(gap<600)conflicts.add(new GapConflict(existing.v().id(),gap,600,600-gap));
            }
            if(!conflicts.isEmpty())result.add(new CandidateConflict(i,candidate.x(),candidate.z(),List.copyOf(conflicts)));
        }
        return List.copyOf(result);
    }

    private record Reallocation(List<Car> cars,int expanded) { }

    /** Move the blocked vehicle plus at most two uncommitted cars on a planning copy. */
    private static Reallocation reallocateFor(Grid grid,List<Car> placed,Vehicle blocked,
                                               Map<Long,List<Car>> staticOptions,int budget) {
        var candidates=new LinkedHashSet<Car>(staticOptions.getOrDefault(blocked.id(),List.of()));
        candidates.addAll(LegPlanner.choices(grid,blocked,placed,null,28100));
        int expanded=0;
        for(var pose:candidates) {
            if(expanded>=budget)break;
            expanded++;
            var conflicts=placed.stream().filter(car->!compatible(pose,car)).toList();
            if(conflicts.isEmpty()||conflicts.size()>2)continue;
            var remaining=new ArrayList<Car>(placed);remaining.removeAll(conflicts);
            if(remaining.stream().anyMatch(car->!compatible(pose,car)))continue;
            var state=new ArrayList<Car>(remaining);state.add(pose);
            var movable=new ArrayList<>(conflicts);
            movable.sort(Comparator.comparingInt((Car car)->staticOptions.getOrDefault(car.v().id(),List.of()).size())
                    .reversed().thenComparing(Comparator.comparingInt((Car car)->car.v().length()*car.v().width()).reversed()));
            if(!allowed(state))continue;
            int[] attempts={expanded};
            if(repack(grid,movable,0,state,staticOptions,budget,attempts))
                return new Reallocation(List.copyOf(state),attempts[0]);
            expanded=attempts[0];
            if(expanded>=budget)break;
        }
        return new Reallocation(null,expanded);
    }

    private static boolean repack(Grid grid,List<Car> movable,int index,List<Car> state,
                                  Map<Long,List<Car>> staticOptions,int budget,int[] expanded) {
        if(index>=movable.size())return true;
        if(expanded[0]>=budget)return false;
        Vehicle vehicle=movable.get(index).v();
        var candidates=new LinkedHashSet<Car>(staticOptions.getOrDefault(vehicle.id(),List.of()));
        candidates.addAll(LegPlanner.choices(grid,vehicle,state,null,28100));
        for(var candidate:candidates) {
            if(expanded[0]++>=budget)return false;
            if(state.stream().anyMatch(car->!compatible(candidate,car)))continue;
            state.add(candidate);
            if(allowed(state)&&repack(grid,movable,index+1,state,staticOptions,budget,expanded))return true;
            state.removeLast();
        }
        return false;
    }

    private record PackedSearch(Schedule schedule,FreeSpaceVoyage.Replay proof,int expanded,
                                int checked,int variants,String phase) { }

    private static PackedSearch lanePackedSearch(ReservationWitness.Fixture fixture,Grid grid,
                                                  List<Vehicle> input,Map<Long,List<Car>> options) {
        var orders=List.of(
                Comparator.comparingInt(Vehicle::board).thenComparingInt(Vehicle::exit)
                        .thenComparing(Comparator.comparingInt((Vehicle v)->v.height()>3000?1:0).reversed())
                        .thenComparing(Comparator.comparingInt((Vehicle v)->v.length()*v.width()).reversed()),
                Comparator.comparingInt(Vehicle::board)
                        .thenComparingInt(v->options.getOrDefault(v.id(),List.of()).size())
                        .thenComparing(Comparator.comparingInt((Vehicle v)->v.length()*v.width()).reversed()),
                Comparator.comparingInt(Vehicle::board).thenComparingInt(Vehicle::exit).reversed()
                        .thenComparing(Comparator.comparingInt(Vehicle::width).reversed())
                        .thenComparing(Comparator.comparingInt(Vehicle::length).reversed()));
        long deadline=System.nanoTime()+PACK_TIME_BUDGET_NS;
        int expanded=0,checked=0,variants=0;
        String phase="LANE_PACK_EXHAUSTED";
        for(var comparator:orders) {
            if(expanded>=PACK_EXPANSION_LIMIT||System.nanoTime()>=deadline) {
                phase=expanded>=PACK_EXPANSION_LIMIT?"PACK_CANDIDATE_LIMIT":"PACK_TIME_LIMIT";break;
            }
            variants++;
            var order=input.stream().sorted(comparator.thenComparingLong(Vehicle::id)).toList();
            var cars=new ArrayList<Car>();
            var seen=new HashSet<String>();
            var metrics=new int[]{0,0};
            var outcome=packDepthFirst(fixture,grid,order,options,cars,0,seen,metrics,deadline);
            expanded+=metrics[0];checked+=metrics[1];
            if(outcome!=null)return new PackedSearch(outcome.schedule(),outcome.proof(),expanded,checked,variants,"LANE_PACK_VALIDATED");
            if(expanded>=PACK_EXPANSION_LIMIT||System.nanoTime()>=deadline) {
                phase=expanded>=PACK_EXPANSION_LIMIT?"PACK_CANDIDATE_LIMIT":"PACK_TIME_LIMIT";break;
            }
        }
        return new PackedSearch(null,null,expanded,checked,variants,phase);
    }

    private record PackedWitness(Schedule schedule,FreeSpaceVoyage.Replay proof) { }
    private static PackedWitness packDepthFirst(ReservationWitness.Fixture fixture,Grid grid,List<Vehicle> order,
            Map<Long,List<Car>> options,List<Car> placed,int depth,Set<String> seen,int[] metrics,long deadline) {
        if(metrics[0]>=PACK_EXPANSION_LIMIT||metrics[1]>=PACK_REPLAY_LIMIT||System.nanoTime()>=deadline)return null;
        if(depth==order.size()) {
            metrics[1]++;
            var schedule=ZonePlan.assemble(fixture,grid,placed);
            var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);
            if(!replay.status().equals("VALID_PLAN"))return null;
            FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);
            return new PackedWitness(schedule,replay);
        }
        Vehicle vehicle=order.get(depth);
        var candidates=new LinkedHashSet<Car>(options.getOrDefault(vehicle.id(),List.of()));
        candidates.addAll(LegPlanner.choices(grid,vehicle,placed,null,28100));
        var ordered=new ArrayList<Car>(candidates);
        ordered.sort(Comparator.comparingDouble((Car candidate)->packingRank(candidate,placed))
                .thenComparingDouble(Car::z).thenComparingDouble(Car::x));
        for(var candidate:ordered) {
            if(metrics[0]++>=PACK_EXPANSION_LIMIT||System.nanoTime()>=deadline)return null;
            if(placed.stream().anyMatch(car->!compatible(candidate,car)))continue;
            placed.add(candidate);
            if(allowed(placed)&&seen.add(signature(placed))) {
                var result=packDepthFirst(fixture,grid,order,options,placed,depth+1,seen,metrics,deadline);
                if(result!=null)return result;
            }
            placed.removeLast();
        }
        return null;
    }

    /** Prefer an exact 600mm edge-to-edge continuation in a lane and put earlier discharges nearer the bow. */
    private static double packingRank(Car candidate,List<Car> placed) {
        double nearest=Double.POSITIVE_INFINITY;
        for(var existing:placed) {
            if(!compatible(candidate,existing))continue;
            if(Math.abs(candidate.x()-existing.x())<1e-6) {
                nearest=Math.min(nearest,Math.min(
                        Math.abs(candidate.lo()-existing.hi()-600),
                        Math.abs(existing.lo()-candidate.hi()-600)));
            }
        }
        if(!Double.isFinite(nearest))nearest=0;
        double exitBias=candidate.v().exit()*(candidate.z()-6600);
        return nearest*1000+exitBias;
    }

    static boolean better(Schedule a, Schedule b) {
        if(b==null) return true;
        var av=ZonePlan.value(a).score(); var bv=ZonePlan.value(b).score();
        int cmp=av.compare(bv);
        if(cmp!=0) return cmp<0;
        var ac=ZonePlan.bookings(a); var bc=ZonePlan.bookings(b);
        return dispersion(ac)<dispersion(bc)-1e-9;
    }

    private static double dispersion(List<Car> cs) {
        double d=0;
        for(int i=0;i<cs.size();i++)for(int j=0;j<i;j++)
            d+=Math.pow((cs.get(i).x()-cs.get(j).x())/1000,2)
                    +Math.pow((cs.get(i).z()-cs.get(j).z())/1000,2);
        return d;
    }

    /** Multi-start construction explores different vehicle orders and lane assignments.
     * A complete proposal is accepted only after the same independent path replay. */
    private static Result construct(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                                    Map<Long,List<Car>> options) {
        return construct(fixture,grid,input,options,null);
    }
    private static Result construct(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                                    Map<Long,List<Car>> options,Long prioritizeVehicleId) {
        return construct(fixture,grid,input,options,prioritizeVehicleId,false);
    }
    private static Result construct(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                                    Map<Long,List<Car>> options,Long prioritizeVehicleId,boolean legacy) {
        return construct(fixture,grid,input,options,prioritizeVehicleId,legacy,Long.MAX_VALUE,Integer.MAX_VALUE);
    }
    private static Result construct(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                                    Map<Long,List<Car>> options,Long prioritizeVehicleId,boolean legacy,
                                    long deadline,int expansionLimit) {
        var random=new Random(72021);
        Schedule best=null; FreeSpaceVoyage.Replay proof=null;
        int expanded=0,checked=0,trials=0;
        var diagnostics=new ArrayList<TrialDiagnostic>();
        String phase="BOUNDED_MULTISTART";
        for(int trial=0;trial<600 && checked<24;trial++) {
            if(expansionLimit!=Integer.MAX_VALUE && (expanded>=expansionLimit || System.nanoTime()>=deadline)) {
                phase=expanded>=expansionLimit?"EXPANSION_LIMIT":"TIME_LIMIT"; break;
            }
            trials++;
            var order=new ArrayList<>(input);
            var jitter=new HashMap<Long,Double>();
            for(var v:input) jitter.put(v.id(),random.nextDouble());
            int mode=trial%(legacy?4:6);
            Comparator<Vehicle> orderBy=switch(mode) {
                case 0 -> Comparator.comparingInt(Vehicle::width).reversed()
                        .thenComparing(Comparator.comparingInt(Vehicle::length).reversed());
                case 1 -> Comparator.comparingInt(Vehicle::exit).reversed()
                        .thenComparing(Comparator.comparingInt(Vehicle::width).reversed());
                case 2 -> Comparator.comparingInt(Vehicle::length).reversed();
                case 3 -> legacy ? Comparator.comparingDouble((Vehicle v)->v.width()+jitter.get(v.id())*900)
                        : Comparator.comparingInt((Vehicle v)->options.getOrDefault(v.id(),List.of()).size())
                            .thenComparing(Comparator.comparingInt(Vehicle::width).reversed());
                case 4 -> Comparator.comparingDouble((Vehicle v)->v.width()+jitter.get(v.id())*900);
                default -> Comparator.comparingInt(Vehicle::exit)
                        .thenComparing(Comparator.comparingInt((Vehicle v)->v.length()*v.width()).reversed());
            };
            order.sort(Comparator.comparingInt(Vehicle::board)
                    .thenComparing(v->prioritizeVehicleId!=null&&v.id()==prioritizeVehicleId?0:1)
                    .thenComparing(orderBy)
                    .thenComparingDouble(v->jitter.get(v.id())).thenComparingLong(Vehicle::id));
            var orderIds=order.stream().map(Vehicle::id).toList();
            var placed=new ArrayList<Car>();
            double mx=0,mz=0;
            Long failedVehicleId=null;
            String stopReason="ALL_VEHICLES_PLACED";
            int candidateCount=0,clearanceRejected=0;
            List<Car> failedPoseCandidates=List.of();
            for(var v:order) {
                var candidates=new LinkedHashSet<>(options.get(v.id()));
                candidates.addAll(LegPlanner.choices(grid,v,placed,null,28100));
                candidateCount=candidates.size();
                int vehicleClearanceRejected=0;
                Car selected=null;double bestRank=Double.POSITIVE_INFINITY;
                for(var c:candidates) {
                    if(expansionLimit!=Integer.MAX_VALUE && (expanded>=expansionLimit || System.nanoTime()>=deadline)) {
                        phase=expanded>=expansionLimit?"EXPANSION_LIMIT":"TIME_LIMIT";
                        failedVehicleId=v.id(); stopReason=phase; failedPoseCandidates=List.of(); break;
                    }
                    expanded++;
                    boolean ok=true;
                    for(var p:placed)if(!compatible(c,p)){ok=false;break;}
                    if(!ok){vehicleClearanceRejected++;continue;}
                    double nx=mx+v.kg()*c.x()/1000, nz=mz+v.kg()*(c.z()-28100)/1000;
                    int risk=0;
                    for(var p:placed) {
                        double dx=Math.abs(c.x()-p.x())-(v.width()+p.v().width())/2d;
                        if(dx>=600)continue;
                        if(p.v().exit()>v.exit() && p.hi()+600<=c.lo())risk++;
                        if(v.exit()>p.v().exit() && c.hi()+600<=p.lo())risk++;
                    }
                    // Alternate depth-first, center-seeking and balance-seeking proposals.
                    double depth=(c.z()-6600)/43000;
                    double balance=ew(nx,nz)*1000;
                    double rank=switch(trial%3) {
                        case 0 -> -depth*3 + balance*0.3;
                        case 1 -> Math.abs(c.z()-28100)/22000 + balance*2;
                        default -> balance*4 - depth;
                    };
                    rank+=risk*3 + random.nextDouble()*(trial%5)*0.35;
                    if(rank<bestRank){bestRank=rank;selected=c;}
                }
                if(!phase.equals("BOUNDED_MULTISTART")) break;
                if(selected==null) {
                    if(phase.equals("BOUNDED_MULTISTART")) {
                        var repaired=reallocateFor(grid,placed,v,options,700);
                        expanded+=repaired.expanded();
                        if(repaired.cars()!=null) {
                            placed.clear();placed.addAll(repaired.cars());
                            mx=0;mz=0;
                            for(var car:placed) {
                                mx+=car.v().kg()*car.x()/1000;
                                mz+=car.v().kg()*(car.z()-28100)/1000;
                            }
                            continue;
                        }
                    }
                    failedVehicleId=v.id();
                    clearanceRejected=vehicleClearanceRejected;
                    failedPoseCandidates=List.copyOf(candidates);
                    stopReason=candidates.isEmpty()?"NO_CANDIDATE_POSE":
                            clearanceRejected==candidateCount?"CLEARANCE_600MM":"NO_FEASIBLE_POSE";
                    break;
                }
                placed.add(selected);
                mx+=v.kg()*selected.x()/1000; mz+=v.kg()*(selected.z()-28100)/1000;
            }
            if(placed.size()!=input.size()) {
                diagnostics.add(new TrialDiagnostic(trial+1,orderIds,placed.size(),failedVehicleId,stopReason,
                        candidateCount,clearanceRejected,posesOf(placed),
                        failedVehicleId==null?List.of():conflictsOf(failedPoseCandidates,placed)));
                if(!phase.equals("BOUNDED_MULTISTART")) break;
                continue;
            }
            if(!allowed(placed)) {
                diagnostics.add(new TrialDiagnostic(trial+1,orderIds,placed.size(),null,"GROUP_OR_WEIGHT_LIMIT",
                        candidateCount,clearanceRejected,posesOf(placed),List.of()));
                continue;
            }
            var schedule=ZonePlan.assemble(fixture,grid,placed);
            checked++;
            var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);
            if(!replay.status().equals("VALID_PLAN")) {
                diagnostics.add(new TrialDiagnostic(trial+1,orderIds,placed.size(),null,"PATH_REPLAY_"+replay.status(),
                        candidateCount,clearanceRejected,posesOf(placed),List.of()));
                continue;
            }
            FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);
            if(better(schedule,best)){best=schedule;proof=replay;}
            diagnostics.add(new TrialDiagnostic(trial+1,orderIds,placed.size(),null,"VALIDATED",
                    candidateCount,clearanceRejected,posesOf(placed),List.of()));
        }
        return new Result(best,proof,expanded,checked,trials,phase,List.copyOf(diagnostics));
    }

    static Map<String,Long> summarizeTrials(List<TrialDiagnostic> diagnostics) {
        var summary=new TreeMap<String,Long>();
        for(var diagnostic:diagnostics) {
            String key="placed="+diagnostic.placedVehicleCount()
                    +", vehicle="+(diagnostic.failedVehicleId()==null?"none":diagnostic.failedVehicleId())
                    +", reason="+diagnostic.stopReason()
                    +", candidates="+diagnostic.candidateCount()
                    +", clearanceRejected="+diagnostic.clearanceRejected();
            summary.merge(key,1L,Long::sum);
        }
        return Collections.unmodifiableMap(summary);
    }
    static Map<Long,Long> summarizeFailedVehicles(List<TrialDiagnostic> diagnostics) {
        var summary=new TreeMap<Long,Long>();
        for(var diagnostic:diagnostics)if(diagnostic.failedVehicleId()!=null)
            summary.merge(diagnostic.failedVehicleId(),1L,Long::sum);
        return Collections.unmodifiableMap(summary);
    }

    public static Result search(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input) {
        if(!fixture.initial().cars().isEmpty()) throw new IllegalArgumentException("ROOT_ONLY");
        // Database query order must not affect the reproducible recommendation or validation.
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input) options.put(v.id(),poses(grid,v));
        if(input.size()>8) {
            var constructed=construct(fixture,grid,input,options);
            if(constructed.schedule()!=null)return constructed;
            var maxRects=MaxRectsVoyageSearch.search(fixture,grid,input);
            if(maxRects.schedule()!=null)
                return new Result(maxRects.schedule(),maxRects.proof(),maxRects.expanded(),maxRects.checked(),
                        maxRects.variants(),"MAXRECTS_VALIDATED",constructed.trialDiagnostics());
            var packed=lanePackedSearch(fixture,grid,input,options);
            if(packed.schedule()!=null)
                return new Result(packed.schedule(),packed.proof(),constructed.expanded()+packed.expanded(),
                        constructed.checked()+packed.checked(),constructed.trials()+packed.variants(),
                        packed.phase(),constructed.trialDiagnostics());
            // A greedy multi-start failure is not proof of infeasibility. Keep an alternate
            // bounded beam for large fleets, and pass every complete proposal through replay.
            var beam=searchBeam(fixture,grid,input,options);
            if(beam.schedule()!=null)return beam;
            var diagnostics=new ArrayList<TrialDiagnostic>(constructed.trialDiagnostics());
            diagnostics.addAll(beam.trialDiagnostics());
            String maxRectsPhase = "MAXRECTS_" + maxRects.failure()
                    + (maxRects.replayFailureDetail() == null ? "" : "(" + maxRects.replayFailureDetail() + ")");
            return new Result(null,null,constructed.expanded()+maxRects.expanded()+packed.expanded()+beam.expanded(),
                    constructed.checked()+maxRects.checked()+packed.checked()+beam.checked(),
                    constructed.trials()+maxRects.variants()+packed.variants()+beam.trials(),
                    maxRectsPhase+"/"+packed.phase()+"/"+beam.searchPhase(),List.copyOf(diagnostics));
        }
        return searchBeam(fixture,grid,input,options);
    }

    static Result searchBeam(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input) {
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input) options.put(v.id(),poses(grid,v));
        return searchBeam(fixture,grid,input,options);
    }

    private static Result searchBeam(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                                     Map<Long,List<Car>> options) {
        var orders=List.of(
                Comparator.comparingInt(Vehicle::width).reversed().thenComparing(Comparator.comparingInt(Vehicle::length).reversed()),
                Comparator.comparingDouble(Vehicle::kg).reversed().thenComparing(Comparator.comparingInt(Vehicle::width).reversed()),
                Comparator.comparingInt(Vehicle::length).reversed().thenComparing(Comparator.comparingInt(Vehicle::width).reversed()));
        Schedule best=null; FreeSpaceVoyage.Replay proof=null;
        int expanded=0,checked=0,variantsRun=0;
        long deadline=System.nanoTime()+BEAM_TIME_BUDGET_NS;
        String phase="BOUNDED_BEAM";
        for(int variant=0;variant<orders.size()*2;variant++) {
            if(expanded>=BEAM_EXPANSION_LIMIT || System.nanoTime()>=deadline) {
                phase=expanded>=BEAM_EXPANSION_LIMIT?"BEAM_EXPANSION_LIMIT":"BEAM_TIME_LIMIT";
                break;
            }
            variantsRun++;
            var order=new ArrayList<>(input);
            order.sort(Comparator.comparingInt(Vehicle::board).thenComparingInt(Vehicle::exit)
                    .thenComparing(orders.get(variant/2)).thenComparingLong(Vehicle::id));
            List<Node> beam=List.of(new Node(List.of(),0,0,0,0,0,""));
            var rank=Comparator.comparingDouble(Node::rank).thenComparing(Node::key);
            for(var v:order) {
                var top=new PriorityQueue<Node>(rank.reversed());
                var keys=new HashSet<String>();
                for(var n:beam) {
                    var stateOptions=new LinkedHashSet<>(options.get(v.id()));
                    // Static poses alone miss edge-aligned gaps created by earlier assignments.
                    // Reuse the established, clearance-aware candidate generator per state.
                    stateOptions.addAll(LegPlanner.choices(grid,v,n.cars(),null,28100));
                    for(var c:stateOptions) {
                        if(expanded>=BEAM_EXPANSION_LIMIT || System.nanoTime()>=deadline) {
                            phase=expanded>=BEAM_EXPANSION_LIMIT?"BEAM_EXPANSION_LIMIT":"BEAM_TIME_LIMIT";
                            break;
                        }
                        expanded++;
                        boolean ok=true;
                        for(var p:n.cars())if(!compatible(c,p)){ok=false;break;}
                        if(!ok)continue;
                        var next=extend(n,c,variant%2);
                        if(top.size()>=WIDTH && rank.compare(next,top.peek())>=0)continue;
                        if(keys.contains(next.key()) || !allowed(next.cars()))continue;
                        if(top.size()>=WIDTH)keys.remove(top.remove().key());
                        top.add(next);keys.add(next.key());
                    }
                    if(!phase.equals("BOUNDED_BEAM"))break;
                }
                if(!phase.equals("BOUNDED_BEAM"))break;
                beam=new ArrayList<>(top);beam.sort(rank);
                if(beam.isEmpty())break;
            }
            if(!phase.equals("BOUNDED_BEAM"))break;
            int tried=0;
            for(var n:beam) {
                if(n.cars().size()!=input.size() || tried++>=REPLAYS)break;
                var schedule=ZonePlan.assemble(fixture,grid,n.cars());
                checked++;
                var replay=FreeSpaceVoyage.replay(fixture,schedule,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);
                if(!replay.status().equals("VALID_PLAN"))continue;
                FreeSpaceVoyage.verifyReplay(fixture,schedule,replay);
                if(better(schedule,best)){best=schedule;proof=replay;}
            }
        }
        return new Result(best,proof,expanded,checked,variantsRun,phase,List.of());
    }

    static Result searchPrioritizingVehicle(ReservationWitness.Fixture fixture,Grid grid,List<Vehicle> input,long vehicleId) {
        if(!fixture.initial().cars().isEmpty())throw new IllegalArgumentException("ROOT_ONLY");
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input)options.put(v.id(),poses(grid,v));
        return construct(fixture,grid,input,options,vehicleId);
    }
    static Result searchMultiStart(ReservationWitness.Fixture fixture,Grid grid,List<Vehicle> input) {
        if(!fixture.initial().cars().isEmpty())throw new IllegalArgumentException("ROOT_ONLY");
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input)options.put(v.id(),poses(grid,v));
        return construct(fixture,grid,input,options);
    }
    static Result searchLegacyMultiStart(ReservationWitness.Fixture fixture,Grid grid,List<Vehicle> input) {
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input)options.put(v.id(),poses(grid,v));
        return construct(fixture,grid,input,options,null,true);
    }
    static Result experiment(ReservationWitness.Fixture fixture, Grid grid, List<Vehicle> input,
                             boolean legacy, long timeMillis, int expansionLimit) {
        if(timeMillis<1 || expansionLimit<1 || !fixture.initial().cars().isEmpty())
            throw new IllegalArgumentException("INVALID_EXPERIMENT_BUDGET");
        long deadline=System.nanoTime()+timeMillis*1_000_000L;
        input=input.stream().sorted(Comparator.comparingLong(Vehicle::id)).toList();
        var options=new HashMap<Long,List<Car>>();
        for(var v:input)options.put(v.id(),poses(grid,v));
        return construct(fixture,grid,input,options,null,legacy,deadline,expansionLimit);
    }
}
