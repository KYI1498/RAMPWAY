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
    private static final int WIDTH = 64;
    private static final int REPLAYS = 12;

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
            int mode=trial%(legacy?4:5);
            Comparator<Vehicle> orderBy=switch(mode) {
                case 0 -> Comparator.comparingInt(Vehicle::width).reversed()
                        .thenComparing(Comparator.comparingInt(Vehicle::length).reversed());
                case 1 -> Comparator.comparingInt(Vehicle::exit).reversed()
                        .thenComparing(Comparator.comparingInt(Vehicle::width).reversed());
                case 2 -> Comparator.comparingInt(Vehicle::length).reversed();
                case 3 -> legacy ? Comparator.comparingDouble((Vehicle v)->v.width()+jitter.get(v.id())*900)
                        : Comparator.comparingInt((Vehicle v)->options.getOrDefault(v.id(),List.of()).size())
                            .thenComparing(Comparator.comparingInt(Vehicle::width).reversed());
                default -> Comparator.comparingDouble((Vehicle v)->v.width()+jitter.get(v.id())*900);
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
        var orders=List.of(
                Comparator.comparingInt(Vehicle::width).reversed().thenComparing(Comparator.comparingInt(Vehicle::length).reversed()),
                Comparator.comparingDouble(Vehicle::kg).reversed().thenComparing(Comparator.comparingInt(Vehicle::width).reversed()),
                Comparator.comparingInt(Vehicle::length).reversed().thenComparing(Comparator.comparingInt(Vehicle::width).reversed()));
        if(input.size()>8) {
            var constructed=construct(fixture,grid,input,options);
            if(constructed.schedule()!=null)return constructed;
            // Large inputs use only the bounded multi-start constructor. The wide beam below
            // grows with vehicle count and is reserved for fleets of at most 24 vehicles.
            if(input.size()>24)return constructed;
        }
        Schedule best=null; FreeSpaceVoyage.Replay proof=null;
        int expanded=0,checked=0;
        for(int variant=0;variant<orders.size()*2;variant++) {
            var order=new ArrayList<>(input);
            order.sort(Comparator.comparingInt(Vehicle::board).thenComparingInt(Vehicle::exit)
                    .thenComparing(orders.get(variant/2)).thenComparingLong(Vehicle::id));
            List<Node> beam=List.of(new Node(List.of(),0,0,0,0,0,""));
            var rank=Comparator.comparingDouble(Node::rank).thenComparing(Node::key);
            for(var v:order) {
                var top=new PriorityQueue<Node>(rank.reversed());
                var keys=new HashSet<String>();
                for(var n:beam)for(var c:options.get(v.id())) {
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
                beam=new ArrayList<>(top);beam.sort(rank);
                if(beam.isEmpty())break;
            }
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
        return new Result(best,proof,expanded,checked,orders.size()*2,"BOUNDED_BEAM",List.of());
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
