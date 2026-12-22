package com.project.rampway.stowage.v74.voyage;

import com.project.rampway.stowage.v74.StowageEngine;

import com.project.rampway.stowage.v74.search.DynamicPlanner;

import com.project.rampway.stowage.v74.geometry.DeckGeometry;
import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.geometry.V681Layout;
import com.project.rampway.stowage.v74.geometry.V68Layout;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.balance.MassWeightedBalanceEvaluator;
import com.project.rampway.stowage.v74.validation.FixedPlacementValidator;
import com.project.rampway.stowage.v74.validation.PlacementValidator;

import java.util.*;
import static com.project.rampway.stowage.v74.StowageEngine.*;
import java.util.stream.Collectors;

/** V7 uses the V681 straight-lane model. Y and yaw are constant zero.
 * Only a physical departure can advance to another visit. */
public final class MultiStopPlanner {
    /** Event coordinator. A held visit keeps the actual snapshot and may be
     * retried with revised unboarded requests. Events are cumulative per visit. */
    public static final class Voyage {
        private State actual=State.empty();
        private int order;
        private String port;
        private final Set<Long> used=new HashSet<>(), off=new HashSet<>(), on=new HashSet<>();
        private Proposal pending;
        private boolean boarding;
        public State actual() { return actual; }
        public int order() { return order; }

        public void discharge(Collection<Long> ids) {
            var fresh=new HashSet<>(ids);
            fresh.removeAll(off);
            if(fresh.isEmpty()) return;
            if(boarding) throw new IllegalStateException("Boarding started");
            actual=unload(actual,order,fresh);
            off.addAll(fresh);
            pending=null;
        }
        public Proposal propose(List<Stop> route, Strategy mode) {
            var now=route.getFirst();
            if(now.order!=order || port!=null && !port.equals(now.port)) throw new IllegalArgumentException("Visit");
            for(var stop:route) for(var v:stop.requests)
                if(used.contains(v.id())) throw new IllegalArgumentException("Reused ID");
            pending=null;
            var result=plan(actual,route,mode);
            port=now.port;
            pending=result;
            return result;
        }
        public Departure board(Collection<Long> ids) {
            if(pending==null) throw new IllegalStateException("No proposal");
            var cumulative=new HashSet<>(ids);
            cumulative.removeAll(on);
            for(var v:pending.stop.requests) if(on.contains(v.id())) cumulative.add(v.id());
            var result=confirm(pending,cumulative);
            FixedPlacementValidator.transition(actual,result.actual,Set.of(),pending.stop.requests.stream()
                    .filter(v->cumulative.contains(v.id()) && !on.contains(v.id())).toList());
            actual=result.actual;
            on.addAll(cumulative);
            used.addAll(cumulative);
            boarding=!on.isEmpty();
            return result;
        }
        public void advance() {
            if(pending==null || !pending.complete() || !actual.ids().equals(pending.candidate.ids()))
                throw new IllegalStateException("HOLD");
            order++;
            off.clear(); on.clear(); pending=null; port=null; boarding=false;
        }
    }

    public enum Strategy { REACTIVE, LOOKAHEAD_1, FULL_VOYAGE }
    public record Stop(int order, String port, List<StowageEngine.Vehicle> requests) {
        public Stop {
            requests = List.copyOf(requests);
            if (order < 0 || port.isBlank()) throw new IllegalArgumentException("Visit");
            var ids = new HashSet<Long>();
            for (var v : requests)
                if (v.board()!=order || !ids.add(v.id())) throw new IllegalArgumentException("Booking");
        }
    }
    public record Layout(List<Integer> widths, List<Double> centers) {
        public Layout {
            widths = List.copyOf(widths);
            centers = List.copyOf(centers);
            var d = V681Layout.deck(1,widths);
            geometry(d,centers).validateFor(d);
        }
        public Deck deck() { return V681Layout.deck(1,widths); }
        public DeckGeometry geometry() { return geometry(deck(),centers); }
        static DeckGeometry geometry(Deck d,List<Double> x) {
            return new DeckGeometry(x,V681Layout.casing(d),V68Layout.stern(d));
        }
    }
    public record State(Layout layout, List<Placement> cars) {
        public State { cars = List.copyOf(cars); Objects.requireNonNull(layout); }
        public static State empty() { return new State(new Layout(List.of(2500),List.of(0d)),List.of()); }
        public Set<Long> ids() {
            return cars.stream().map(p->p.vehicle().id()).collect(Collectors.toUnmodifiableSet());
        }
        public double kg() { return cars.stream().mapToDouble(p->p.vehicle().kg()).sum(); }
        public MassWeightedBalanceEvaluator.Segment balance(int stop) {
            var s = MassWeightedBalanceEvaluator.evaluate(layout.deck(),cars,175277,List.of(stop)).segments().getFirst();
            if (s.activeCount()!=cars.size()) throw new IllegalStateException("Not an active departure");
            return s;
        }
    }
    public record Proposal(Stop stop, State residual, State candidate, List<Rejection> rejected,
                           List<Set<Long>> forecast, int futureMisses, int evaluated) {
        public Proposal { rejected=List.copyOf(rejected); forecast=List.copyOf(forecast); }
        public boolean complete() { return rejected.isEmpty(); }
    }
    public record Departure(State actual, boolean ready) {}
    public static State unload(State arrival,int order, Collection<Long> confirmations) {
        if (order<0 || order==0 && !arrival.cars.isEmpty()) throw new IllegalArgumentException("Arrival");
        FixedPlacementValidator.validate(arrival,Math.max(0,order-1));
        var off = Set.copyOf(confirmations);
        if (!arrival.ids().containsAll(off)) throw new IllegalArgumentException("Unknown unload");
        for (var p:arrival.cars) if (off.contains(p.vehicle().id())) {
            if (p.vehicle().exit()!=order) throw new IllegalArgumentException("Wrong visit");
            for (var q:arrival.cars)
                if (p.lane()==q.lane() && q.z()<p.z() && !off.contains(q.vehicle().id()))
                    throw new IllegalArgumentException("BLOCKED_UNLOAD");
        }
        var left = new State(arrival.layout,arrival.cars.stream().filter(p->!off.contains(p.vehicle().id())).toList());
        FixedPlacementValidator.transition(arrival,left,off,List.of());
        return left;
    }

    /** A missing unload confirmation holds the visit. Retry with cumulative events on the arrival snapshot. */
    public static Proposal plan(State residual, List<Stop> remaining, Strategy strategy) {
        remaining = List.copyOf(remaining);
        var now = remaining.getFirst();
        var ids = new HashSet<>(residual.ids());
        int next=now.order;
        for (var stop:remaining) {
            if (stop.order!=next++) throw new IllegalArgumentException("Visit sequence");
            for (var v:stop.requests)
                if (!ids.add(v.id()) || v.exit()>remaining.getLast().order) throw new IllegalArgumentException("OD/ID");
        }
        if (residual.cars.stream().anyMatch(p->p.vehicle().exit()<=now.order))
            throw new IllegalStateException("UNCONFIRMED_UNLOAD");
        FixedPlacementValidator.validate(residual,now.order);
        int horizon=switch(strategy) {
            case REACTIVE -> 0;
            case LOOKAHEAD_1 -> Math.min(1,remaining.size()-1);
            case FULL_VOYAGE -> remaining.size()-1;
        };
        for(var car:residual.cars) if(car.vehicle().exit()>remaining.getLast().order)
            throw new IllegalArgumentException("Exit outside voyage");
        var options = candidates(residual,now,false);
        Choice best=null;
        int misses=Integer.MAX_VALUE;
        List<Set<Long>> prediction=List.of();
        double score=Double.POSITIVE_INFINITY;
        int evaluated=0;
        for (var c:options) {
            if(evaluated==10000) break;
            evaluated++;
            if (best!=null && c.errors.size()>best.errors.size()) continue;
            var simulated=c.state;
            var predicted=new ArrayList<Set<Long>>();
            int lost=0;
            double cost=c.cost;
            for(int i=1;i<=horizon;i++) {
                var visit=remaining.get(i);
                var off=simulated.cars.stream().filter(p->p.vehicle().exit()==visit.order).map(p->p.vehicle().id()).toList();
                var left=unload(simulated,visit.order,off);
                var trial=candidates(left,visit,true).getFirst();
                lost+=trial.errors.size();
                simulated=trial.state;
                predicted.add(simulated.ids());
                cost+=trial.cost/(i+1);
            }
            if(best==null || c.errors.size()<best.errors.size() || lost<misses || lost==misses && cost<score) {
                best=c; misses=lost; score=cost; prediction=predicted;
            }
        }
        return new Proposal(now,residual,best.state,best.errors,prediction,misses,evaluated);
    }

    /** Partial boarding events are preserved, but never release a confirmed-set hold. */
    public static Departure confirm(Proposal plan, Collection<Long> events) {
        var loaded=Set.copyOf(events);
        var left=plan.residual;
        var stop=plan.stop;
        var additions=stop.requests.stream().filter(v->loaded.contains(v.id())).toList();
        if (loaded.size()!=additions.size() || !plan.candidate.ids().containsAll(loaded))
            throw new IllegalArgumentException("Unplanned load");
        for(var p:plan.candidate.cars) if(loaded.contains(p.vehicle().id()))
            for(var q:plan.candidate.cars) if(p.lane()==q.lane() && q.z()>p.z()
                    && !left.ids().contains(q.vehicle().id()) && !loaded.contains(q.vehicle().id()))
                throw new IllegalArgumentException("BLOCKED_LOAD_SEQUENCE");
        var actual=new State(plan.candidate.layout,plan.candidate.cars.stream()
                .filter(p->left.ids().contains(p.vehicle().id()) || loaded.contains(p.vehicle().id())).toList());
        FixedPlacementValidator.transition(left,actual,Set.of(),additions);
        FixedPlacementValidator.validate(actual,stop.order);
        return new Departure(actual,plan.complete() && additions.size()==stop.requests.size());
    }

    private record Choice(State state,List<Rejection> errors,double cost) {}
    private static List<Choice> candidates(State left,Stop stop,boolean fast) {
        if(stop.requests.isEmpty()) return List.of(new Choice(left,List.of(),left.balance(stop.order).centerScore()));
        var choices=new ArrayList<Choice>();
        var seen=new HashSet<State>();
        for(var layout:layouts(left,stop)) {
            var d=layout.deck();
            var geometry=layout.geometry();
            for(int variant=0;variant<(fast?2:12);variant++) {
                var engine=new StowageEngine(variant%2==0?0.5:0,variant%3==1,variant>=8?0.12:0)
                        .withOrdering(variant%4);
                var r=engine.plan(d,stop.order,left.cars,stop.requests,geometry);
                var state=new State(layout,r.placements());
                if(!seen.add(state)) continue;
                new PlacementValidator().validate(new DynamicPlanner.Plan(d,r),stop.order,left.cars,stop.requests,geometry);
                FixedPlacementValidator.transition(left,state,Set.of(),r.placements().stream()
                        .skip(left.cars.size()).map(Placement::vehicle).toList());
                var b=state.balance(stop.order);
                choices.add(new Choice(state,r.rejected(),b.centerScore()));
            }
        }
        if(!left.cars.isEmpty() && stop.requests.size()>1) {
            compact(left,stop,choices,seen);
        }
        if(!fast && left.cars.isEmpty() && stop.requests.size()>=10 && stop.requests.stream().allMatch(v->v.height()<=HeightZoneProfile.JOB.openMaxHeightMm)) {
            for(var layout:layouts(left,stop)) {
                if(layout.widths.size()<4 || Collections.frequency(layout.widths,2500)<2) continue;
                if(stop.requests.stream().anyMatch(v->v.width()>1900)) cluster(choices,seen,layout,stop);
                for(int i=0;i<layout.widths.size();i++) if(layout.widths.get(i)==2500)
                    partition(choices,seen,layout,stop,i);
            }
        }
        choices.sort(Comparator.comparingInt((Choice c)->c.errors.size()).thenComparingDouble(Choice::cost));
        return choices;
    }

    // Keep intermediate destinations out of one lane. Solve the other lanes
    // first, then load the reserved batch using the unchanged V681 engine.
    private static void partition(List<Choice> choices,Set<State> seen,Layout l,Stop stop,int lane) {
        var ordered=stop.requests.stream().sorted(Comparator.comparingInt(StowageEngine.Vehicle::exit)
                .reversed().thenComparingInt(StowageEngine.Vehicle::length)).toList();
        int last=ordered.getFirst().exit(),first=ordered.getLast().exit();
        var w=new ArrayList<>(l.widths);
        var x=new ArrayList<>(l.centers);
        w.remove(lane); x.remove(lane);
        var other=new Layout(w,x);
        var single=new Layout(List.of(l.widths.get(lane)),List.of(l.centers.get(lane)));
        var engine=new StowageEngine();
        for(int count=0;count<=Math.min(6,ordered.size());count++) {
            if(count>0 && ordered.get(count-1).exit()!=last) break;
            var reserved=new ArrayList<>(ordered.subList(0,count));
            for(var v:ordered) {
                if(v.exit()!=first || reserved.contains(v)) continue;
                reserved.add(v);
                if(reserved.size()<5) continue;
                var a=engine.plan(single.deck(),stop.order,List.of(),reserved,single.geometry());
                if(!a.rejected().isEmpty()) break;
                var rest=new ArrayList<>(ordered);
                rest.removeAll(reserved);
                var b=engine.plan(other.deck(),stop.order,List.of(),rest,other.geometry());
                if(!b.rejected().isEmpty()) continue;
                var ps=new ArrayList<Placement>();
                for(var p:b.placements()) ps.add(new Placement(p.vehicle(),p.lane()>=lane?p.lane()+1:p.lane(),p.x(),p.z(),ps.size()+1));
                for(var p:a.placements()) ps.add(new Placement(p.vehicle(),lane,p.x(),p.z(),ps.size()+1));
                var state=new State(l,ps);
                if(state.kg()>175277 || !LoadingGroupPolicy.DEFAULT.allows(ordered) || !seen.add(state)) continue;
                FixedPlacementValidator.validate(state,stop.order);
                FixedPlacementValidator.transition(State.empty(),state,Set.of(),ordered);
                choices.add(new Choice(state,List.of(),state.balance(stop.order).centerScore()));
            }
        }
    }

    // Fill narrow lanes first so wide access remains available. Every subplan
    // is evaluated at the real lane centre and revalidated on the full deck.
    private static void compact(State left,Stop stop,List<Choice> choices,Set<State> seen) {
        var l=left.layout;
        var lanes=new ArrayList<Integer>();
        for(int i=0;i<l.widths.size();i++) lanes.add(i);
        lanes.sort(Comparator.comparingInt(l.widths::get));
        var ps=new ArrayList<>(left.cars);
        var rest=new ArrayList<>(stop.requests);
        var engine=new StowageEngine();
        for(int i:lanes) {
            var local=new Layout(List.of(l.widths.get(i)),List.of(l.centers.get(i)));
            var fixed=left.cars.stream().filter(p->p.lane()==i)
                    .map(p->new Placement(p.vehicle(),0,p.x(),p.z(),null)).toList();
            var batch=engine.plan(local.deck(),stop.order,fixed,rest,local.geometry());
            for(var p:batch.placements().subList(fixed.size(),batch.placements().size())) {
                ps.add(new Placement(p.vehicle(),i,p.x(),p.z(),ps.size()-left.cars.size()+1));
                rest.remove(p.vehicle());
            }
        }
        if(!rest.isEmpty()) return;
        var state=new State(l,ps);
        if(state.kg()>175277 || !LoadingGroupPolicy.DEFAULT.allows(ps.stream().map(Placement::vehicle).toList())
                || !seen.add(state)) return;
        FixedPlacementValidator.validate(state,stop.order);
        FixedPlacementValidator.transition(left,state,Set.of(),stop.requests);
        choices.add(new Choice(state,List.of(),state.balance(stop.order).centerScore()));
    }

    // Generate destination-clustered alternatives. Use the same accessible-end rule as V681.
    private static void cluster(List<Choice> choices,Set<State> seen,Layout l,Stop stop) {
        if(l.widths.size()!=4 || Collections.frequency(l.widths,2500)!=2 || !l.widths.contains(1900)) return;
        var random=new Random(681);
        var sorted=stop.requests.stream().sorted(Comparator.comparingInt(StowageEngine.Vehicle::exit).reversed()
                .thenComparing(Comparator.comparingInt(StowageEngine.Vehicle::width).reversed())).toList();
        var d=l.deck();
        var g=l.geometry();
        if(!LoadingGroupPolicy.DEFAULT.allows(sorted) || sorted.stream().mapToDouble(StowageEngine.Vehicle::kg).sum()>175277) return;
        for(int round=0;round<100;round++) {
            var ps=new ArrayList<Placement>();
            var ends=new double[4];
            Arrays.fill(ends,Double.POSITIVE_INFINITY);
            int previous=-1;
            var lanes=new ArrayList<>(List.of(0,1,2,3));
            for(var v:sorted) {
                if(previous!=v.exit() || random.nextInt(5)==0) Collections.shuffle(lanes,random);
                previous=v.exit();
                for(int lane:lanes) {
                    if(v.width()>l.widths.get(lane)) continue;
                    double x=l.centers.get(lane);
                    double end=g.heightRestrictedEnd(x,v,Math.min(ends[lane],g.accessibleEnd(d,x,v.width())));
                    if(end-v.length()<6600) continue;
                    ps.add(new Placement(v,lane,x,end-v.length()/2.0,ps.size()+1));
                    ends[lane]=end-v.length()-600;
                    break;
                }
            }
            if(ps.size()!=sorted.size()) continue;
            var state=new State(l,ps);
            if(!seen.add(state)) continue;
            FixedPlacementValidator.validate(state,stop.order);
            FixedPlacementValidator.transition(State.empty(),state,Set.of(),sorted);
            choices.add(new Choice(state,List.of(),state.balance(stop.order).centerScore()));
        }
    }
    // Preserve the index, width and centre of every occupied lane. Refit only empty slots.
    private static Set<Layout> layouts(State left,Stop stop) {
        var result=new LinkedHashSet<Layout>();
        result.add(left.layout);
        var widths=new TreeSet<Integer>();
        for(var v:stop.requests) if(v.width()<=11600) widths.add(v.width());
        widths.add(2500);
        var occupied=new BitSet();
        for(var p:left.cars) occupied.set(p.lane());
        if(!occupied.isEmpty()) {
            for(int i=0;i<=left.layout.widths.size();i++) {
                if(occupied.get(i)) continue;
                var w=new ArrayList<>(left.layout.widths);
                var x=new ArrayList<>(left.layout.centers);
                double lo=i==0?-5800:x.get(i-1)+w.get(i-1)/2.0+600;
                double hi=i+1>=w.size()?5800:x.get(i+1)-w.get(i+1)/2.0-600;
                for(int size:widths) if(hi-lo>=size) {
                    if(i==w.size()){ w.add(size); x.add(0d); }
                    w.set(i,size); x.set(i,(lo+hi)/2);
                    result.add(new Layout(w,x));
                }
            }
        } else {
            for(int a:widths) for(int b:widths) for(int n=1;n<=5;n++) for(int k=1;k<=n;k++) {
                int slack=11600-(n-1)*600-k*a-(n-k)*b;
                if(slack<0) continue;
                var w=new ArrayList<>(Collections.nCopies(n,b));
                Collections.fill(w.subList(0,k),a);
                for(int j=0;j<n;j++) {
                    var d=V681Layout.deck(1,w);
                    for(double shift:new double[]{0,-slack/2.0,slack/2.0}) {
                        var x=new ArrayList<Double>();
                        for(int i=0;i<n;i++) x.add(d.x(i)+shift);
                        result.add(new Layout(w,x));
                    }
                    Collections.rotate(w,1);
                }
            }
        }
        return result;
    }
}

