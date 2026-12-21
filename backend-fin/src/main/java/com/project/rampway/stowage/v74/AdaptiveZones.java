package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;

/** Root-only geometric exploration. An execution never enters this candidate pool. */
public final class AdaptiveZones {
    public record Candidate(Schedule plan,Value value,Evidence proof,String source) {}
    public record Failure(String source,Grid grid,String reason,int count) {}
    public static final class Stats {
        public int attempts,generated,duplicates,paths,accepted,noChange,rejects,checked;
        public long pathNanos,verifyNanos,totalNanos;
        public final Map<String,Failure> samples=new LinkedHashMap<>();
        public final Map<String,Integer> configs=new TreeMap<>();
    }
    public record Result(Candidate baseline,Candidate uniform,Candidate free,Candidate protectedPlan,
                         Candidate strict,List<Candidate> frontier,Stats stats) {}
    private final Fixture f;
    private final int k,budget;
    private final List<Vehicle> cars;
    private final Random random=new Random(721);
    private final Stats stats=new Stats();
    private final List<Candidate> frontier=new ArrayList<>();
    private final List<Candidate> pool=new ArrayList<>();
    private record RootKey(Grid grid,List<Car> bookings) {}
    private final Set<RootKey> seen=new HashSet<>();
    private Candidate base,uniform,free,protectedPlan,strict;
    private final int lowWidth,wideWidth;
    private Grid active;
    private List<Car> probePartial=List.of();
    private Vehicle probeFailure;
    private boolean tracing;
    public List<Car> partial(){return probePartial;}
    public Vehicle failure(){return probeFailure;}
    private static final Comparator<Candidate> rank=Comparator.comparingDouble((Candidate c)->c.value.score().peak())
            .thenComparingDouble(c->c.value.score().mean()).thenComparingDouble(c->c.value.score().mx());
    public AdaptiveZones(Fixture f,int k,int budget) {
        check(f.initial().cars().isEmpty() && k>0 && budget>=0,"ROOT_ONLY");
        this.f=f;this.k=k;this.budget=budget;cars=f.requests();
        lowWidth=cars.stream().filter(v->v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm).mapToInt(Vehicle::width).max().orElse(0);
        wideWidth=cars.stream().mapToInt(Vehicle::width).max().orElseThrow();
    }
    public static Candidate checked(Fixture f,Schedule plan,String source) {
        var proof=route(f,plan);ZoneReplay.replay(f,plan,proof);
        return new Candidate(plan,value(plan),proof,source);
    }
    private static boolean better(Candidate a,Candidate b) {
        return a.value.score().compare(b.value.score())<0 && a.value.score().peak()<=b.value.score().peak()+EW_TOL;
    }
    private static boolean dominates(Candidate a,Candidate b) {
        var x=a.value.score();var y=b.value.score();
        return x.mx()<=y.mx() && x.mz()<=y.mz() && x.peak()<=y.peak();
    }
    private void offer(Candidate a) {
        if(!a.plan.zoned() && better(a,uniform))uniform=a;
        if(better(a,free))free=a;
        if(a.value.eligible(base.value,false) && better(a,protectedPlan))protectedPlan=a;
        if(a.value.eligible(base.value,true) && better(a,strict))strict=a;
        if(frontier.stream().noneMatch(x->dominates(x,a))) {
            frontier.removeIf(x->dominates(a,x));frontier.add(a);
        }
        pool.add(a);
        if(pool.size()>k*3) trim();
    }
    private void trim() {
        pool.sort(rank);
        var kept=new ArrayList<Candidate>();var keys=new HashSet<String>();
        for(var x:pool) {
            var grid=x.plan.frames().getFirst().grid();
            var leg=x.value.legs().get(x.value.score().worst());
            String key=grid.bow().size()+"/"+grid.stern().size()+"/"+grid.cut()+"/"+x.value.score().worst()
                +"/"+Math.round(leg.mx()/2000)+"/"+Math.round(leg.mz()/10000)+"/"+x.proof.moves().stream().filter(m->m.path().size()>2).count();
            boolean unique=keys.add(key);
            if(kept.size()<k/2 || unique)kept.add(x);
            if(kept.size()>=k)break;
        }
        for(var x:pool)if(kept.size()<k && !kept.contains(x))kept.add(x);
        pool.clear();pool.addAll(kept);
    }
    private void reject(String source,String reason) {
        stats.rejects++;
        String key=source+"/"+(active==null?"NA":active.bow().size()+"-"+active.stern().size())+"/"+reason.split(" ")[0];
        var prev=stats.samples.get(key);
        stats.samples.put(key,prev==null?new Failure(source,active,reason,1):
            new Failure(source,prev.grid,prev.reason,prev.count+1));
    }
    private void test(String source,Grid g,List<Car> bookings) {
        if(bookings==null){stats.noChange++;return;}
        stats.generated++;
        if(!seen.add(new RootKey(g,bookings.stream().sorted(Comparator.comparingLong(c->c.v().id())).toList()))){stats.duplicates++;return;}
        var p=assemble(f,g,bookings);var val=value(p);
        long t=System.nanoTime();Evidence proof;
        stats.paths++;
        try {proof=route(f,p);} finally {stats.pathNanos+=System.nanoTime()-t;}
        t=System.nanoTime();
        try {ZoneReplay.replay(f,p,proof);stats.checked++;}finally{stats.verifyNanos+=System.nanoTime()-t;}
        stats.accepted++;
        offer(new Candidate(p,val,proof,source));
    }
    private static List<Segment> band(String id,double from,double to,int n,int width,int style) {
        int slack=11600-n*width-600*(n-1);
        check(n>0 && slack>=0,"WIDTH_SUM");
        var xs=new ArrayList<Double>();
        for(int i=0;i<n;i++) {
            double extra=switch(style) {
                case 1 -> (i<n/2?0:i>=(n+1)/2?slack:slack/2d);
                case 2 -> 0;case 3 -> slack;
                case 4 -> n==1?slack/2d:Math.floor(slack*(double)i/(n-1));
                default -> slack/2d;
            };
            xs.add(-5800+width/2d+i*(width+600)+extra);
        }
        return lanes(id,from,to,Collections.nCopies(n,width),xs);
    }
    private int capacity(int w){return 12200/(w+600);}
    private Grid mixed(boolean whole,int n) {
        int peak=0;
        for(var stop:f.visits()) peak=Math.max(peak,(int)cars.stream().filter(v->v.width()==wideWidth &&
            v.board()<=stop.order() && stop.order()<v.exit()).count());
        int narrow=lowWidth;
        if(narrow==0 || narrow==wideWidth)narrow=cars.stream().mapToInt(Vehicle::width).min().orElseThrow();
        var widths=new ArrayList<>(Collections.nCopies(Math.min(capacity(wideWidth),peak),wideWidth));
        int free=12200-widths.size()*(wideWidth+600);
        while(free>=narrow+600){widths.add(narrow);free-=narrow+600;}
        Collections.shuffle(widths,random);
        var deck=V681Layout.deck(1,widths);
        var xs=new ArrayList<Double>();
        double offset=(n%3-1)*free/2d;
        for(int i=0;i<widths.size();i++)xs.add(deck.x(i)+offset);
        if(whole)return new Grid(49600,lanes("U",6600,49600,widths,xs),List.of());
        double cut=n%2==0?25100:Math.rint(22000+random.nextDouble()*7000);
        int r=Math.max(1,lowWidth);
        return new Grid(cut,lanes("B",6600,cut,widths,xs),band("S",cut,49600,Math.min(capacity(r),widths.size()),r,n%5));
    }
    private Grid generate(int n,boolean whole) {
        if(n>=30 && n%3!=0)return mixed(whole,n);
        int w=wideWidth,r=lowWidth==0?w:lowWidth;
        if(n%5==4)r=cars.get(random.nextInt(cars.size())).width();
        int b=capacity(w),s=capacity(r);
        if(whole)return new Grid(49600,band("U",6600,49600,1+random.nextInt(b),w,n%5),List.of());
        int countB=n<30?Math.max(1,b-n%3):1+random.nextInt(b);
        int countS=n<30?Math.max(1,s-(n/3)%3):1+random.nextInt(s);
        int bs=n<30?0:random.nextInt(5),ss=n<30?1:random.nextInt(5);
        double cut=n<30 || n%2==0?25100:Math.rint(25100+(random.nextDouble()-0.5)*6200);
        return new Grid(cut,band("B",6600,cut,countB,w,bs),band("S",cut,49600,countS,r,ss));
    }
    private static boolean concurrent(Vehicle v,Vehicle q){return v.board()<q.exit() && q.board()<v.exit();}
    // Independent proposal for a single booking. Intervals in front of and behind
    // other bookings are constrained by the event order, not by a lane number.
    private Car fit(Grid grid,Segment l,Vehicle v,List<Car> placed,int original,boolean center) {
        if(v.width()>l.width())return null;
        double lo=l.start()+v.length()/2d;
        double hi=Math.min(l.limit(v.width()),v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?HeightZoneProfile.JOB.heightBoundaryMm:49600)-v.length()/2d;
        for(var b:placed) {
            var q=b.v();
            if(!concurrent(v,q) || Math.abs(l.x()-b.x())>=(v.width()+q.width())/2d+600)continue;
            // Straight shared column: for staggered bands allow the path checker
            // to decide if a departure can detour around the other footprint.
            if(b.hi()+600<=l.start() || l.end()+600<=b.lo())continue;
            boolean front=v.board()>q.board() || v.exit()<q.exit();
            boolean back=v.board()<q.board() || v.exit()>q.exit();
            if(front && back)return null;
            if(back)lo=Math.max(lo,b.hi()+600+v.length()/2d);
            else hi=Math.min(hi,b.lo()-600-v.length()/2d);
        }
        if(hi<lo)return null;
        return car(grid,v,l.x(),center?Math.clamp(28100d,lo,hi):hi,original<0?(l.zone().equals("S")?grid.stern():grid.bow()).indexOf(l):original);
    }
    public Grid sectionExample(){return generate(0,false);}
    /** Builds an uncommitted complete parking candidate; it is not an access proof. */
    public Schedule probeStatic(Grid layout,int variant) {
        tracing=true;probeFailure=null;probePartial=List.of();
        try {return assemble(f,layout,fill(layout,variant));}
        finally {tracing=false;}
    }
    public Candidate probe(Grid layout,int variant) {
        tracing=true;probeFailure=null;probePartial=List.of();
        try {return checked(f,assemble(f,layout,fill(layout,variant)),"SECTION_PROBE");}
        finally {tracing=false;}
    }
    private List<Car> fill(Grid grid,int variant) {
        var batch=new ArrayList<>(cars);
        Collections.shuffle(batch,random);
        batch.sort(Comparator.comparingInt((Vehicle a)->a.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?0:1)
            .thenComparing(Comparator.comparingInt(Vehicle::exit).reversed())
            .thenComparingInt(Vehicle::board)
            .thenComparingInt(v->variant%3==0?-v.length():variant%3==1?-v.width():0));
        if(tracing && variant>=8)batch.sort(Comparator.comparingInt((Vehicle a)->a.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?-a.length():0));
        var ps=new ArrayList<Car>();
        for(var v:batch) {
            Car best=null;double min=Double.POSITIVE_INFINITY;
            for(var l:grid.all()) {
                var candidate=fit(grid,l,v,ps,-1,false);
                if(candidate==null)continue;
                double cost=-candidate.z()+random.nextDouble()*((variant%4)*4000);
                if(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm) {
                    double moment=0;
                    for(var b:ps) if(concurrent(v,b.v())) moment+=b.v().kg()*b.x();
                    cost+=Math.abs(moment/v.kg()+l.x())*2;
                    if(variant%2==0)cost+=Math.abs(l.x())*3;
                }
                if(cost<min){min=cost;best=candidate;}
            }
            if(best==null && tracing){probePartial=List.copyOf(ps);probeFailure=v;}
            if(best==null)throw new IllegalArgumentException("NO_SLOT visit="+v.board()+" id="+v.id()+" l="+v.length()+
                " w="+v.width()+" h="+v.height()+" exit="+v.exit()+" after="+ps.size());
            ps.add(best);
        }
        return ps;
    }
    // Convert a tentative plan into a new physical layout BEFORE any boarding.
    // A crossing booking contributes its full width to both bands.
    private Grid split(List<Car> ps,double cut) {
        var front=new TreeMap<Double,Integer>();var rear=new TreeMap<Double,Integer>();
        for(var a:ps) {
            if(a.lo()<cut)front.merge(a.x(),a.v().width(),Math::max);
            if(a.hi()>cut)rear.merge(a.x(),a.v().width(),Math::max);
        }
        if(front.isEmpty())front.put(0d,wideWidth);
        if(rear.isEmpty())rear.put(0d,Math.max(1,lowWidth));
        return new Grid(cut,lanes("B",6600,cut,List.copyOf(front.values()),List.copyOf(front.keySet())),
            lanes("S",cut,49600,List.copyOf(rear.values()),List.copyOf(rear.keySet())));
    }
    private static List<Car> remap(Grid g,List<Car> ps) {
        var out=new ArrayList<Car>();
        for(var a:ps)out.add(car(g,a.v(),a.x(),a.z(),a.originalLane()));
        return out;
    }
    private void splitTrial(List<Car> ps,double cut,String name) {
        active=split(ps,cut);
        test(name,active,remap(active,ps));
    }
    private static boolean sameGrid(Schedule p) {
        var g=p.frames().getFirst().grid();return p.frames().stream().allMatch(s->s.grid().equals(g));
    }
    private List<Car> shift(Candidate parent,List<Car> ps,boolean lateral) {
        var g=active;var l=g.all().get(random.nextInt(g.all().size()));
        var moved=new ArrayList<Car>();
        double lo=-50000,hi=50000;
        if(lateral) {
            lo=-5800+l.width()/2d-l.x();hi=5800-l.width()/2d-l.x();
            for(var o:g.all()) if(l.zone().equals(o.zone()) && l!=o) {
                double gap=(l.width()+o.width())/2d+600;
                if(o.x()<l.x())lo=Math.max(lo,o.x()+gap-l.x());else hi=Math.min(hi,o.x()-gap-l.x());
            }
        }
        for(var a:ps)if(a.occupied().contains(l)) {
            if(a.occupied().size()!=1)return null;
            moved.add(a);
            if(lateral && a.hi()>41900) {
                if(a.x()<0)hi=Math.min(hi,-1400-a.right());else lo=Math.max(lo,1400-a.left());
            }
            if(!lateral) {
                lo=Math.max(lo,l.start()-a.lo());hi=Math.min(hi,Math.min(l.limit(a.v().width()),a.v().height()>HeightZoneProfile.JOB.coveredMaxHeightMm?HeightZoneProfile.JOB.heightBoundaryMm:49600)-a.hi());
                for(var b:ps)if(!b.occupied().contains(l) && concurrent(a.v(),b.v()) &&
                        Math.abs(a.x()-b.x())<(a.v().width()+b.v().width())/2d+600) {
                    if(b.z()<a.z())lo=Math.max(lo,b.hi()+600-a.lo());
                    else hi=Math.min(hi,b.lo()-600-a.hi());
                }
            }
        }
        if(moved.isEmpty() || hi<=lo)return null;
        var value=parent.value;
        int leg=random.nextInt(3)==0?random.nextInt(value.legs().size()-1):value.score().worst();
        double kg=0;for(var a:moved)if(a.v().board()<=leg && leg<a.v().exit())kg+=a.v().kg();
        double ideal=kg==0?0:-(lateral?value.legs().get(leg).mx():value.legs().get(leg).mz())*1000/kg;
        double d=switch(random.nextInt(7)){
            case 0->lo;case 1->hi;case 2->lo+random.nextDouble()*(hi-lo);default->ideal;
        };
        d=Math.clamp(Math.rint(d*4)/4,lo,hi);
        if(d==0)return null;
        if(lateral) {
            var b=new ArrayList<>(g.bow());var s=new ArrayList<>(g.stern());
            var which=b.contains(l)?b:s;
            which.set(which.indexOf(l),new Segment(l.id(),l.zone(),l.x()+d,l.width(),l.start(),l.end()));
            active=new Grid(g.cut(),b,s);
        }
        var out=new ArrayList<Car>();
        for(var a:ps)out.add(moved.contains(a)?car(active,a.v(),a.x()+(lateral?d:0),a.z()+(lateral?0:d),a.originalLane()):a);
        return out;
    }
    // Reconfigure vacant bands at a later visit only. The occupied signatures
    // and the original approach edges to every residual are kept verbatim.
    public static Schedule emptySuffix(Fixture f,Schedule seed,int visit,Grid replacement) {
        var frames=new ArrayList<>(seed.frames());
        var prev=frames.get(visit-1);
        for(var a:prev.cars()) if(a.v().exit()>visit) {
            check(replacement.occupy(a.v(),a.x(),a.z()).equals(a.occupied()),"FIXED_SEGMENT");
            if(a.lo()>=prev.grid().cut())check(replacement.bow().containsAll(prev.grid().bow()),"ACCESS_RELATION");
        }
        for(int i=visit;i<frames.size();i++)frames.set(i,new Frame(replacement,remap(replacement,frames.get(i).cars())));
        var candidate=new Schedule(frames);checked(f,candidate,"EMPTY_SUFFIX");return candidate;
    }
    private List<Car> reassign(List<Car> ps) {
        var a=ps.remove(random.nextInt(ps.size()));
        var lanes=active.all();var l=lanes.get(random.nextInt(lanes.size()));
        var b=fit(active,l,a.v(),ps,a.originalLane(),random.nextBoolean());
        if(b==null || b.equals(a))return null;
        ps.add(b);return ps;
    }
    public Result search(Schedule baseline) {
        long clock=System.nanoTime();
        base=checked(f,baseline,"V72");uniform=free=protectedPlan=strict=base;
        frontier.add(base);pool.add(base);
        var roots=bookings(baseline);
        for(int n=0;n<budget;n++) {
            stats.attempts++;active=null;String source="SPLIT";
            try {
                if(n<32) {
                    var v=roots.get(random.nextInt(roots.size()));
                    double z=n==0?25100:n%2==0?v.hi():v.lo();
                    if(z<=6600 || z>=49600)z=25100;
                    splitTrial(roots,z,source);
                } else if(n<budget/5 || n%17==0) {
                    boolean full=n>=62 && n%4==0;
                    source=full?"NEW_UNIFORM":"NEW_ZONE";
                    active=generate(n-32,full);
                    String label=active.bow().size()+"/"+active.stern().size();
                    stats.configs.merge(label,1,Integer::sum);
                    test(source,active,fill(active,n));
                } else {
                    if(n%k==0)trim();
                    var parent=switch(random.nextInt(6)) {
                        case 0->protectedPlan;case 1->free;case 2->strict;
                        default->pool.get(random.nextInt(Math.min(pool.size(),k)));
                    };
                    var ps=bookings(parent.plan);
                    if(!parent.plan.zoned() || !sameGrid(parent.plan) || n%19==0) {
                        double cut=n%2==0?25100:Math.rint(14000+random.nextDouble()*23000);
                        splitTrial(ps,cut,source);
                    } else {
                        active=parent.plan.frames().getFirst().grid();
                        int op=random.nextInt(5);
                        source=op<2?"SEGMENT_X":op==2?"SEGMENT_Z":"REASSIGN";
                        var next=op<3?shift(parent,ps,op<2):reassign(ps);
                        test(source,active,next);
                    }
                }
            } catch(IllegalArgumentException|IllegalStateException ex){reject(source,ex.getMessage());}
        }
        stats.totalNanos=System.nanoTime()-clock;
        return new Result(base,uniform,free,protectedPlan,strict,List.copyOf(frontier),stats);
    }
}

