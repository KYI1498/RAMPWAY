package com.project.rampway.stowage.v74.balance;

import com.project.rampway.stowage.v74.space.ReservationWitness;
import com.project.rampway.stowage.v74.search.FutureSpaceBeam;
import com.project.rampway.stowage.v74.StowageEngine;

import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.geometry.V681Layout;
import com.project.rampway.stowage.v74.validation.FixedPlacementValidator;

import java.util.*;
import static com.project.rampway.stowage.v74.voyage.MultiStopPlanner.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.project.rampway.stowage.v74.StowageEngine.Placement;

/**
 * Beam over complete, not-yet-executed schedules. One variable per booking:
 * each edit is made at board time and projected unchanged through exit-1.
 * The prefix and all vehicles already on board are read-only.
 */
public final class VoyageBalance {
    public static final double EPS=1e-10;
    public static final int SEED=72021;
    static final double XREF=175277*6.4,ZREF=175277*22.1;
    public record Score(double peak,double mean,double maxE,double mx,double mz,double meanE,int worst) {
        public int compare(Score other) {
            double[] a={peak,mean,maxE,mx/XREF,mz/ZREF,meanE};
            double[] b={other.peak,other.mean,other.maxE,other.mx/XREF,other.mz/ZREF,other.meanE};
            for(int i=0;i<a.length;i++) if(Math.abs(a[i]-b[i])>EPS) return Double.compare(a[i],b[i]);
            return 0;
        }
    }
    public record Plan(List<State> steps,Score score,List<MassWeightedBalanceEvaluator.Segment> legs) {
        public Plan { steps=List.copyOf(steps); legs=List.copyOf(legs); }
    }
    public static Plan evaluate(List<State> steps) {
        var legs=new ArrayList<MassWeightedBalanceEvaluator.Segment>();
        double peak=0,mean=0,maxE=0,mx=0,mz=0,meanE=0;int worst=0;
        for(int i=0;i<steps.size()-1;i++) {
            var b=steps.get(i).balance(i);legs.add(b);
            if(b.weightedScore()>peak){peak=b.weightedScore();worst=i;}
            mean+=b.weightedScore();meanE+=b.centerScore();
            maxE=Math.max(maxE,b.centerScore());mx=Math.max(mx,Math.abs(b.mxKgM()));mz=Math.max(mz,Math.abs(b.mzKgM()));
        }
        int n=Math.max(1,legs.size());
        return new Plan(steps,new Score(peak,mean/n,maxE,mx,mz,meanE/n,worst),legs);
    }
    public static final class Stats {
        public int attempted,valid,dedup,invalid,noChange,pruned,rounds,wins,replayed,engineCalls;
        public long rolloutNs,validationNs,wallNs;
        public boolean timeout;
        public final Map<String,Integer> failures=new TreeMap<>();
    }
    public record Result(Plan plan,Stats stats,List<Plan> predictions) {}
    private final Fixture f;
    private final int k,budget;
    private final Stats stats=new Stats();
    private final Random rnd=new Random(SEED);
    private final long guardNs;
    private long start;
    private VoyageBalance(Fixture f,int width,int budget,long millis) {
        if(width<1 || budget<0 || millis<0) throw new IllegalArgumentException("budget");
        this.f=f;this.k=width;this.budget=budget;this.guardNs=millis*1_000_000L;
    }
    private void validate(Plan p) {
        long t=System.nanoTime();
        var scored=replay(f,capture(f,p.steps));
        check(Math.abs(scored.peakEw()-p.score.peak)<EPS && Math.abs(scored.meanEw()-p.score.mean)<EPS,"SCORE");
        stats.replayed++;stats.validationNs+=System.nanoTime()-t;
    }
    private static double low(Placement p){return p.z()-p.vehicle().length()/2d;}
    private static double high(Placement p){return p.z()+p.vehicle().length()/2d;}
    private static double end(double x,Vehicle v){
        if(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm)return HeightZoneProfile.JOB.heightBoundaryMm;
        return Math.abs(x)-v.width()/2d<1400?41900:49600;
    }
    // Convex one-dimensional minimax for a translation. Every affected leg
    // includes the other vehicles, including those boarding later.
    private static double objective(Plan plan,double[] kg,double shift,boolean x) {
        double maximum=0;
        for(int i=0;i<kg.length;i++) if(kg[i]>0) {
            var b=plan.legs.get(i);double d=kg[i]*shift/1000;
            double a=(b.mxKgM()+(x?d:0))/XREF,c=(b.mzKgM()+(x?0:d))/ZREF;
            maximum=Math.max(maximum,a*a+c*c);
        }
        return maximum;
    }
    private double translation(Plan plan,double[] kg,double lo,double hi,boolean x,int variant) {
        if(variant==1)return lo;
        if(variant==2)return hi;
        if(variant==3)return lo+rnd.nextDouble()*(hi-lo);
        double l=lo,h=hi;
        for(int j=0;j<40;j++) {
            double a=(2*l+h)/3,b=(l+2*h)/3;
            if(objective(plan,kg,a,x)<objective(plan,kg,b,x)) h=b;else l=a;
        }
        return Math.clamp(Math.rint((l+h)*2)/4,lo,hi);
    }
    // Translate a lane, or a common group of lanes, only if unoccupied by residuals.
    private List<State> lateral(Plan p,int from,int lane,boolean all,int variant) {
        double lo=-11600,hi=11600;var kg=new double[p.legs.size()];
        for(int j=from;j<p.legs.size();j++) {
            var s=p.steps.get(j);var w=s.layout().widths();var x=s.layout().centers();
            if(!all && lane>=w.size())return null;
            for(int i=0;i<w.size();i++) if(all || lane==i) {
                double left=all||i==0?-5800:x.get(i-1)+w.get(i-1)/2d+600;
                double right=all||i==w.size()-1?5800:x.get(i+1)-w.get(i+1)/2d-600;
                lo=Math.max(lo,left+w.get(i)/2d-x.get(i));
                hi=Math.min(hi,right-w.get(i)/2d-x.get(i));
            }
            for(var a:s.cars()) if(all || a.lane()==lane) {
                if(a.vehicle().board()<from)return null;
                kg[j]+=a.vehicle().kg();
                if(high(a)>41900) {
                    if(a.x()<0) hi=Math.min(hi,-1400-a.vehicle().width()/2d-a.x());
                    else lo=Math.max(lo,1400+a.vehicle().width()/2d-a.x());
                }
            }
        }
        if(hi<=lo)return null;
        double delta=translation(p,kg,lo,hi,true,variant);
        if(delta==0)return null;
        var steps=new ArrayList<>(p.steps);
        for(int j=from;j<p.legs.size();j++) {
            var s=p.steps.get(j);var x=new ArrayList<>(s.layout().centers());
            for(int i=0;i<x.size();i++)if(all||lane==i)x.set(i,x.get(i)+delta);
            var layout=new Layout(s.layout().widths(),x);
            var ps=s.cars().stream().map(a->new Placement(a.vehicle(),a.lane(),x.get(a.lane()),a.z(),a.loadingOrder())).toList();
            steps.set(j,new State(layout,ps));
        }
        return steps;
    }
    private List<State> longitudinal(Plan p,int from,Placement a,boolean block,int variant) {
        var v=a.vehicle();double lo=-50000,hi=50000;var kg=new double[p.legs.size()];
        var moving=new HashSet<Long>();
        moving.add(v.id());
        if(block) for(var s:p.steps) for(var b:s.cars())
            if(b.lane()==a.lane() && b.vehicle().board()>=from && b.z()>=a.z()) moving.add(b.vehicle().id());
        for(int j=from;j<p.legs.size();j++) {
            var s=p.steps.get(j);
            for(var q:s.cars()) if(moving.contains(q.vehicle().id())) {
                kg[j]+=q.vehicle().kg();
                lo=Math.max(lo,6600-low(q));hi=Math.min(hi,end(q.x(),q.vehicle())-high(q));
                for(var other:s.cars()) if(q.lane()==other.lane() && !moving.contains(other.vehicle().id())) {
                    if(other.z()<q.z())lo=Math.max(lo,high(other)+600-low(q));
                    else hi=Math.min(hi,low(other)-600-high(q));
                }
            }
        }
        if(hi<=lo)return null;
        double delta=translation(p,kg,lo,hi,false,variant);
        if(delta==0)return null;
        var steps=new ArrayList<>(p.steps);
        for(int j=from;j<p.legs.size();j++) if(kg[j]>0) {
            var s=p.steps.get(j);
            steps.set(j,new State(s.layout(),s.cars().stream().map(q->moving.contains(q.vehicle().id())?
                new Placement(q.vehicle(),q.lane(),q.x(),q.z()+delta,q.loadingOrder()):q).toList()));
        }
        return steps;
    }
    // Enumerate legal free Z intervals in another lane. Intersection across
    // the entire OD prevents a future vehicle from passing through a residual.
    private List<State> insert(Plan p,Placement a,int lane,int variant) {
        var v=a.vehicle();double lo=6600+v.length()/2d,hi=49600-v.length()/2d;
        var l=p.steps.get(v.board()).layout();
        double x=l.centers().get(lane);int width=l.widths().get(lane);
        if(width<v.width())return null;
        hi=Math.min(hi,end(x,v)-v.length()/2d);
        var kg=new double[p.legs.size()];
        for(int i=v.board();i<v.exit();i++) {
            var s=p.steps.get(i);kg[i]=v.kg();
            if(lane>=s.layout().widths().size() || s.layout().widths().get(lane)!=width ||
                s.layout().centers().get(lane)!=x)return null;
            for(var b:s.cars()) if(b.lane()==lane && b.vehicle().id()!=v.id()) {
                var q=b.vehicle();
                boolean front=v.board()>q.board() || v.exit()<q.exit();
                boolean back=v.board()<q.board() || v.exit()>q.exit();
                if(front && back)return null;
                if(!front && !back)front=rnd.nextBoolean();
                if(front)hi=Math.min(hi,low(b)-600-v.length()/2d);
                else lo=Math.max(lo,high(b)+600+v.length()/2d);
            }
        }
        if(lo>hi)return null;
        double z=a.z()+translation(p,kg,lo-a.z(),hi-a.z(),false,variant);
        return replace(p,a,new Placement(v,lane,x,z,null),null,null);
    }
    private List<State> replace(Plan p,Placement a,Placement na,Placement b,Placement nb) {
        var steps=new ArrayList<>(p.steps);
        int start=b==null?a.vehicle().board():Math.min(a.vehicle().board(),b.vehicle().board());
        for(int j=start;j<p.legs.size();j++) {
            var s=steps.get(j);var ps=new ArrayList<Placement>();
            for(var q:s.cars()) {
                var at=q.vehicle().id()==a.vehicle().id()?na:b!=null && q.vehicle().id()==b.vehicle().id()?nb:q;
                // A virtual slot may cease to exist when an empty lane was refitted
                // at another visit. Reject that alternative before indexing geometry.
                if(at.lane()<0 || at.lane()>=s.layout().widths().size())
                    throw new IllegalArgumentException("LANE_NOT_PRESENT");
                ps.add(at==q?q:new Placement(q.vehicle(),at.lane(),at.x(),at.z(),null));
            }
            steps.set(j,new State(s.layout(),ps));
        }
        return steps;
    }
    // At the unexecuted root only: refit the physical widths to the widest
    // booking in each lane over its lifetime, then permute the lane order.
    private List<State> refit(Plan p) {
        int n=p.steps.stream().mapToInt(s->s.layout().widths().size()).max().orElseThrow();
        int[] widths=new int[n];var order=new ArrayList<Integer>();
        for(var s:p.steps)for(var a:s.cars())widths[a.lane()]=Math.max(widths[a.lane()],a.vehicle().width());
        for(int i=0;i<n;i++)if(widths[i]>0)order.add(i);
        if(rnd.nextBoolean())Collections.shuffle(order,rnd);
        else if(rnd.nextBoolean())Collections.reverse(order);
        int used=600*(order.size()-1)+Arrays.stream(widths).sum();
        if(used>11600)return null;
        var w=order.stream().map(i->widths[i]).toList();
        var d=V681Layout.deck(1,w);
        double lo=(used-11600)/2d,hi=-lo;
        double[] kg=new double[p.legs.size()];
        double[] base=new double[kg.length];
        for(int j=0;j<kg.length;j++) for(var a:p.steps.get(j).cars()) {
            double x=d.x(order.indexOf(a.lane()));
            if(high(a)>41900) {
                if(x<0)hi=Math.min(hi,-1400-a.vehicle().width()/2d-x);
                else lo=Math.max(lo,1400+a.vehicle().width()/2d-x);
            }
            kg[j]+=a.vehicle().kg();base[j]+=a.vehicle().kg()*x;
        }
        if(lo>hi)return null;
        int target=p.score.worst;
        double shift=switch(rnd.nextInt(5)){
            case 0 -> lo; case 1 -> hi;
            case 2 -> (lo+hi)/2;
            default -> Math.clamp(Math.rint(-base[target]/Math.max(1,kg[target])),lo,hi);
        };
        var xs=new ArrayList<Double>();for(int i=0;i<w.size();i++)xs.add(d.x(i)+shift);
        var layout=new Layout(w,xs);var steps=new ArrayList<State>();
        for(var s:p.steps) {
            var ps=new ArrayList<Placement>();
            for(var a:s.cars()){
                int lane=order.indexOf(a.lane());
                ps.add(new Placement(a.vehicle(),lane,xs.get(lane),a.z(),a.loadingOrder()));
            }
            steps.add(new State(layout,ps));
        }
        return steps;
    }
    private List<State> candidate(Plan p,int from,List<Placement> pool,int trial) {
        if(from==0 && f.initial().cars().isEmpty() && trial%9==0)return refit(p);
        var a=pool.get(rnd.nextInt(pool.size()));
        if(trial%3==0) a=pool.get(rnd.nextInt(Math.min(5,pool.size())));
        var l=p.steps.get(a.vehicle().board()).layout();
        int variant=rnd.nextInt(10);variant=variant<7?0:variant-6;
        int op=rnd.nextInt(12);
        if(op<3)return lateral(p,from,a.lane(),op==2,variant);
        if(op<7)return longitudinal(p,from,a,op==6,variant);
        if(op<10)return insert(p,a,rnd.nextInt(l.widths().size()),variant);
        var b=pool.get(rnd.nextInt(pool.size()));
        if(a.vehicle().id()==b.vehicle().id())return null;
        return replace(p,a,b,b,a);
    }
    private static List<Placement> pool(Plan p,int from) {
        var list=new ArrayList<Placement>();
        for(int j=from;j<p.legs.size();j++) for(var a:p.steps.get(j).cars())
            if(a.vehicle().board()==j)list.add(a);
        list.sort(Comparator.comparingDouble((Placement a)->a.vehicle().kg()*(a.vehicle().exit()-a.vehicle().board())).reversed());
        return list;
    }

    private List<State> suffix(Plan p,int from) {
        var steps=new ArrayList<>(p.steps);
        var engine=new StowageEngine(rnd.nextBoolean()?0:0.5,rnd.nextBoolean(),rnd.nextBoolean()?0.12:0)
            .withOrdering(rnd.nextInt(4));
        for(int i=from;i<f.visits().size();i++) {
            var stop=f.visits().get(i);
            var s=FutureSpaceBeam.discharged(i==0?f.initial():steps.get(i-1),stop);
            var layout=p.steps.get(i).layout();
            stats.engineCalls++;
            var r=engine.plan(layout.deck(),i,s.cars(),stop.requests(),layout.geometry());
            if(!r.rejected().isEmpty()) throw new IllegalArgumentException(r.rejected().getFirst().reason());
            steps.set(i,new State(layout,r.placements()));
        }
        return steps;
    }
    private static final Comparator<Plan> RANK=Comparator.comparingDouble((Plan p)->p.score.peak)
        .thenComparingDouble(p->p.score.mean).thenComparingDouble(p->p.score.maxE)
        .thenComparingDouble(p->p.score.mx).thenComparingDouble(p->p.score.mz).thenComparingDouble(p->p.score.meanE);
    private List<Plan> shortlist(List<Plan> choices) {
        choices.sort(RANK);
        var buckets=new HashSet<String>();var chosen=new ArrayList<Plan>();var later=new ArrayList<Plan>();
        for(var p:choices) {
            var leg=p.legs.get(p.score.worst);
            String key=p.score.worst+"/"+Math.round(leg.mxKgM()/1000)+"/"+Math.round(leg.mzKgM()/3000);
            if(chosen.size()<k/2 || buckets.add(key)) chosen.add(p);else later.add(p);
            if(chosen.size()==k)break;
        }
        chosen.addAll(later.subList(0,Math.min(k-chosen.size(),later.size())));
        stats.pruned+=choices.size()-chosen.size();
        return chosen;
    }
    private Plan refine(Plan best,int from,int allowance,List<Plan> seeds) {
        var beam=new ArrayList<Plan>();beam.add(best);
        for(var seed:seeds) if(!seed.steps.equals(best.steps))beam.add(seed);
        var seen=new HashSet<List<State>>();
        for(var p:beam)seen.add(p.steps);
        int until=stats.attempted+allowance;
        while(stats.attempted<until) {
            var choices=new ArrayList<>(beam);
            var pools=beam.stream().map(p->pool(p,from)).toList();
            if(pools.getFirst().isEmpty())break;
            int batch=Math.min(until-stats.attempted,Math.max(32,k*3));
            stats.rounds++;
            for(int n=0;n<batch;n++) {
                if(System.nanoTime()-start>=guardNs){stats.timeout=true;return best;}
                int index=n%beam.size();var p=beam.get(index);
                int serial=stats.attempted++;
                try {
                    var alt=serial%41==40?suffix(p,from+rnd.nextInt(p.legs.size()-from)):
                        candidate(p,from,pools.get(index),serial);
                    if(alt==null){stats.noChange++;continue;}
                    // Key scope is one fixture, revision, policy, prefix and visit.
                    // Immutable states include the exact past and all OD placements.
                    if(!seen.add(alt)){stats.dedup++;continue;}
                    long tick=System.nanoTime(),validationBefore=stats.validationNs;
                    try {
                        for(int j=from;j<alt.size();j++)if(alt.get(j)!=p.steps.get(j)) {
                            var s=alt.get(j);
                            ReservationWitness.physical(s,j);
                            var prev=j==0?f.initial():alt.get(j-1);
                            var due=new HashSet<Long>();
                            for(var a:prev.cars())if(a.vehicle().exit()==j)due.add(a.vehicle().id());
                            FixedPlacementValidator.transition(prev,s,due,f.visits().get(j).requests());
                        }
                        var next=evaluate(alt);
                        stats.valid++;
                        if(next.score.compare(best.score)<0 && next.score.peak<=best.score.peak) {
                            validate(next);best=next;stats.wins++;
                        }
                        choices.add(next);
                    } finally {stats.rolloutNs+=System.nanoTime()-tick-(stats.validationNs-validationBefore);}
                } catch(IllegalStateException|IllegalArgumentException e) {
                    stats.invalid++;stats.failures.merge(String.valueOf(e.getMessage()),1,Integer::sum);
                }
            }
            beam=new ArrayList<>(shortlist(choices));
            if(!beam.contains(best))beam.set(beam.size()-1,best);
        }
        return best;
    }
    /** A stale revision is never committed. The caller may supply revised
     * remaining bookings to replanRemaining after recording the real discharge. */
    public static State commit(Fixture f,String pinned,int order,State arrival,Collection<Long> off,
                               Collection<Long> on,Plan plan) {
        check(pinned.equals(f.fingerprint()),"HOLD_REVISION");
        replay(f,capture(f,plan.steps));
        var expected=order==0?f.initial():plan.steps.get(order-1);
        check(expected.equals(arrival),"HOLD_ARRIVAL");
        var left=unload(arrival,order,off);
        check(left.cars().stream().noneMatch(p->p.vehicle().exit()<=order),"HOLD_PENDING");
        var stop=f.visits().get(order);
        var p=new Proposal(stop,left,plan.steps.get(order),List.of(),List.of(),0,0);
        var result=confirm(p,on);
        check(result.ready() && result.actual().equals(p.candidate()),"HOLD_BOARD");
        return result.actual();
    }
    public static FutureSpaceBeam.Decision replanRemaining(State actual,List<Stop> remaining,String revision) {
        var result=FutureSpaceBeam.search(actual,new FutureSpaceBeam.Revision(revision,remaining),
            16,2500,List.of(),new FutureSpaceBeam.Audit(){});
        check(result.proposal().complete() && result.proposal().futureMisses()==0,"HOLD_SEARCH_LIMIT");
        return result;
    }
    public static Result optimize(Fixture f,List<List<State>> inputs,int width,int budget,long guardMs) {
        return new VoyageBalance(f,width,budget,guardMs).run(inputs);
    }
    private Result run(List<List<State>> inputs) {
        start=System.nanoTime();
        check(!inputs.isEmpty(),"HOLD_NO_FULL_SET");
        var seeds=new ArrayList<Plan>();
        for(var s:inputs) {var plan=evaluate(s);validate(plan);seeds.add(plan);}
        var best=seeds.getFirst();
        for(var p:seeds) if(p.score.compare(best.score)<0 && p.score.peak<=best.score.peak)best=p;
        var fixed=hash(f.initial());String pin=f.fingerprint();
        var accepted=new ArrayList<State>();var predictions=new ArrayList<Plan>();
        var actual=f.initial();
        int last=f.visits().size()-1;
        for(int i=0;i<=last;i++) {
            var stop=f.visits().get(i);
            var off=actual.cars().stream().filter(p->p.vehicle().exit()==stop.order()).map(a->a.vehicle().id()).toList();
            var left=unload(actual,i,off);
            if(i<last && !stats.timeout) {
                int allocation=i==0?budget*7/10:(budget-stats.attempted)/(last-i);
                best=refine(best,i,allocation,i==0?seeds:List.of());
            }
            check(best.steps.subList(0,i).equals(accepted),"PREFIX_CHANGED");
            predictions.add(best);
            var on=stop.requests().stream().map(Vehicle::id).toList();
            long tick=System.nanoTime();
            actual=commit(f,pin,i,actual,off,on,best);
            stats.validationNs+=System.nanoTime()-tick;stats.replayed++;
            FixedPlacementValidator.transition(left,actual,Set.of(),stop.requests());
            accepted.add(actual);
        }
        check(fixed.equals(hash(f.initial())) && accepted.equals(best.steps),"BRANCH_LEAK");
        validate(best);
        stats.wallNs=System.nanoTime()-start;
        return new Result(best,stats,List.copyOf(predictions));
    }
}

