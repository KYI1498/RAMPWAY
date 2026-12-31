package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.project.rampway.stowage.v74.MultiStopPlanner.State;

/** Physical identity is independent of any ordinal in a display array. */
public final class ZonePlan {
    private ZonePlan() {}
    public record Segment(String id,String zone,double x,int width,double start,double end) {
        public Segment {
            check(!id.isEmpty() && width>0 && start>=6600 && end<=49600 && start<end &&
                Math.abs(x)+width/2d<=5800,"SEGMENT_WALL");
        }
        public double limit(int vehicleWidth) {
            return Math.abs(x)-vehicleWidth/2d<1400 ? Math.min(end,41900):end;
        }
    }
    public record Grid(double cut,List<Segment> bow,List<Segment> stern) {
        public Grid {
            bow=List.copyOf(bow);stern=List.copyOf(stern);
            check(cut>6600 && cut<=49600 && !bow.isEmpty() && (cut==49600)==stern.isEmpty(),"ZONE_BOUNDS");
            var ids=new HashSet<String>();
            for(var part:List.of(bow,stern)) {
                Segment prev=null;
                for(var l:part) {
                    check(ids.add(l.id) && l.start==(part==bow?6600:cut) && l.end==(part==bow?cut:49600),"SEGMENT_ID");
                    if(prev!=null)check(l.x-prev.x>=(l.width+prev.width)/2d+600,"LANE_GAP");
                    prev=l;
                }
            }
        }
        public List<Segment> all(){
            var r=new ArrayList<>(bow);r.addAll(stern);return r;
        }
        public List<Segment> occupy(Vehicle v,double x,double z) {
            var ids=new ArrayList<Segment>(2);
            double lo=z-v.length()/2d,hi=z+v.length()/2d;
            for(var lanes:List.of(bow,stern)) {
                if(lanes.isEmpty() || lo>=lanes.getFirst().end || hi<=lanes.getFirst().start)continue;
                Segment chosen=null;
                for(var l:lanes) if(l.x==x && l.width>=v.width() && Math.min(hi,l.end)<=l.limit(v.width())) chosen=l;
                if(chosen==null)throw new IllegalArgumentException("NO_COMPATIBLE_SEGMENT");
                ids.add(chosen);
            }
            check(!ids.isEmpty(),"OUTSIDE_GRID");
            return List.copyOf(ids);
        }
    }
    public record Car(Vehicle v,double x,double z,int originalLane,List<Segment> occupied) {
        public Car {occupied=List.copyOf(occupied);}
        public double lo(){return z-v.length()/2d;}
        public double hi(){return z+v.length()/2d;}
        public double left(){return x-v.width()/2d;}
        public double right(){return x+v.width()/2d;}
        public String signature(){return x+"|0|"+z+"|0|"+originalLane+"|"+v.width()+"|"+v.length()+"|"+occupied;}
    }
    public static Car car(Grid grid,Vehicle v,double x,double z,int original) {
        return new Car(v,x,z,original,grid.occupy(v,x,z));
    }
    /** Physical-coordinate placement for DYNAMIC lane policy; path and clearance proofs remain mandatory. */
    public static Car dynamicCar(Grid grid,Vehicle v,double x,double z) {
        double lo=z-v.length()/2d,hi=z+v.length()/2d;
        var occupied=new ArrayList<Segment>();
        for(var lanes:List.of(grid.bow(),grid.stern()))if(!lanes.isEmpty()) {
            double start=lanes.getFirst().start(),end=lanes.getFirst().end();
            if(lo<end && hi>start)
                occupied.add(new Segment("DYNAMIC:"+v.id()+":"+lanes.getFirst().zone(),
                        lanes.getFirst().zone(),x,v.width(),start,end));
        }
        if(occupied.isEmpty())throw new IllegalArgumentException("OUTSIDE_DYNAMIC_DECK");
        return new Car(v,x,z,-1,occupied);
    }
    public record Frame(Grid grid,List<Car> cars) {
        public Frame {cars=List.copyOf(cars);}
        public TreeSet<Long> ids(){var r=new TreeSet<Long>();for(var a:cars)r.add(a.v.id());return r;}
    }
    public record Schedule(List<Frame> frames) {
        public Schedule {frames=List.copyOf(frames);}
        public String fingerprint(){return hash(HeightZoneProfile.JOB.bind("zone-1")+"/"+this);}
        public boolean zoned(){return frames.stream().anyMatch(s->!s.grid.stern.isEmpty());}
    }
    public static List<Segment> lanes(String zone,double from,double to,List<Integer> widths,List<Double> centers) {
        var lanes=new ArrayList<Segment>();
        for(int i=0;i<widths.size();i++) lanes.add(new Segment(zone+"-"+i,zone,centers.get(i),widths.get(i),from,to));
        return List.copyOf(lanes);
    }
    public static Schedule legacy(List<State> states) {
        var frames=new ArrayList<Frame>();
        for(var s:states) {
            var g=new Grid(49600,lanes("U",6600,49600,s.layout().widths(),s.layout().centers()),List.of());
            frames.add(new Frame(g,s.cars().stream().map(p->car(g,p.vehicle(),p.x(),p.z(),p.lane())).toList()));
        }
        return new Schedule(frames);
    }
    public static Schedule assemble(Fixture f,Grid grid,List<Car> bookings) {
        var r=new ArrayList<Frame>();
        for(var visit:f.visits()) {
            var ps=new ArrayList<Car>();
            for(var c:bookings) if(c.v.board()<=visit.order() && c.v.exit()>visit.order())ps.add(c);
            r.add(new Frame(grid,ps));
        }
        return new Schedule(r);
    }
    public static List<Car> bookings(Schedule p) {
        var r=new ArrayList<Car>();
        for(int i=0;i<p.frames.size();i++)for(var c:p.frames.get(i).cars)if(c.v.board()==i)r.add(c);
        return r;
    }
    public static final double EW_TOL=1e-10, AX_TOL=1e-6;
    public record Leg(double kg,double mx,double mz,double leftKg,double bowKg) {
        public double ew(){return Math.hypot(mx/6.4,mz/22.1)/175277;}
        public double e(){return kg==0?0:ew()*175277/kg;}
    }
    public record Value(VoyageBalance.Score score,List<Leg> legs) {
        public boolean eligible(Value reference,boolean strict) {
            if(score.peak()>reference.score.peak()+EW_TOL || score.mx()>reference.score.mx()+AX_TOL)return false;
            if(strict)for(int i=0;i<legs.size();i++)if(Math.abs(legs.get(i).mx)>Math.abs(reference.legs.get(i).mx)+AX_TOL)return false;
            return true;
        }
    }
    public static Value value(Schedule plan) {return evaluate(plan,StabilityScore.enabled);}
    static Value evaluate(Schedule plan,boolean stable) {
        var legs=new ArrayList<Leg>();double peak=0,sum=0,e=0,mean=0,ax=0,az=0;int worst=0;
        for(var s:plan.frames) {
            double w=0,x=0,z=0,port=0,bow=0;
            for(var a:s.cars) {
                double m=a.v.kg();w+=m;x+=m*a.x/1000;z+=m*(a.z-28100)/1000;
                port+=a.x<0?m:a.x==0?m/2:0;bow+=a.z<28100?m:a.z==28100?m/2:0;
            }
            var leg=new Leg(w,x,z,port,bow);
            if(stable){leg=StabilityScore.sum(s.cars);x=leg.mx();z=leg.mz();}
            if(leg.ew()>peak){peak=leg.ew();worst=legs.size();}
            legs.add(leg);sum+=leg.ew();e=Math.max(e,leg.e());mean+=leg.e();
            ax=Math.max(ax,Math.abs(x));az=Math.max(az,Math.abs(z));
        }
        int n=Math.max(1,legs.size()-1);
        return new Value(new VoyageBalance.Score(peak,sum/n,e,ax,az,mean/n,worst),List.copyOf(legs));
    }
    public record Point(double x,double z) {}
    public record Move(int stop,int index,boolean entering,Car car,String edge,List<Point> path,double gap) {
        public Move {path=List.copyOf(path);}
    }
    public record Evidence(List<Move> moves,int fixed) {public Evidence{moves=List.copyOf(moves);}}
    // A straight virtual approach or a monotone, nonholonomic-unverified translation.
    // The entire width of the maneuver area is available at z=0, inside the wall margins.
    static double clearance(Car a,List<Point> path,Collection<Car> live) {
        double gap=Double.POSITIVE_INFINITY;
        for(int i=1;i<path.size();i++) {
            var p=path.get(i-1);var q=path.get(i);
            double x0=Math.min(p.x,q.x)-a.v.width()/2d,x1=Math.max(p.x,q.x)+a.v.width()/2d;
            double z0=Math.min(p.z,q.z)-a.v.length()/2d,z1=Math.max(p.z,q.z)+a.v.length()/2d;
            if(x0< -5800 || x1>5800 || z1>49600 || z1>41900 && x0<1400 && x1> -1400 ||
                a.v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm && z1>HeightZoneProfile.JOB.heightBoundaryMm)return -1;
            for(var b:live)if(b.v.id()!=a.v.id()) {
                double sep=Math.max(Math.max(x0-b.right(),b.left()-x1),Math.max(z0-b.hi(),b.lo()-z1));
                if(sep<600)return sep;
                gap=Math.min(gap,sep);
            }
        }
        return gap;
    }
    public static Move connect(Grid g,Car a,Collection<Car> live,int visit,int index,boolean in) {
        boolean rear=a.lo()>=g.cut;
        for(int pass=0;pass<2;pass++) for(var lane:g.bow) {
            if(lane.width<a.v.width() || (pass==0)!=(lane.x==a.x) || !rear && lane.x!=a.x)continue;
            double half=a.v.length()/2d;
            var p=new Point(lane.x,-half);var q=new Point(a.x,a.z);
            double run=Math.max(a.v.length(),2*Math.abs(lane.x-a.x));
            for(int choice=0;choice<(lane.x==a.x?1:4);choice++) {
                var path=new ArrayList<Point>();path.add(p);
                if(a.x!=lane.x) {
                    double finish=switch(choice) {
                        case 0 -> Math.min(a.z,g.cut);
                        case 1 -> Math.min(a.z,g.cut+half);
                        case 2 -> a.z;
                        default -> Math.min(a.z,g.cut-half);
                    };
                    if(finish-run<half)continue;
                    path.add(new Point(lane.x,finish-run));path.add(new Point(a.x,finish));
                }
                if(!path.getLast().equals(q))path.add(q);
                double gap=clearance(a,path,live);
                if(gap<600)continue;
                if(!in)Collections.reverse(path);
                return new Move(visit,index,in,a,lane.id+"->"+a.occupied.getLast().id,path,gap);
            }
        }
        return null;
    }
    public static Evidence route(Fixture f,Schedule plan) {
        var log=new ArrayList<Move>();var live=new LinkedHashMap<Long,Car>();int fixed=0;
        Grid previous=null;
        for(var stop:f.visits()) {
            int i=stop.order();var s=plan.frames.get(i);int sequence=0;
            var off=live.values().stream().filter(a->a.v.exit()==i).sorted(Comparator.comparingDouble(Car::z)).toList();
            for(var a:off) {
                var move=connect(previous,a,live.values(),i,sequence++,false);
                if(move==null)throw blocked(a,i,false,live.values());
                log.add(move);live.remove(a.v.id());
            }
            fixed+=live.size();
            for(var a:s.cars) if(a.v.board()<i)check(a.equals(live.get(a.v.id())),"FIXED_CONFLICT");
            var on=s.cars.stream().filter(a->a.v.board()==i).sorted(Comparator.comparingDouble(Car::z).reversed()).toList();
            for(var a:on) {
                var move=connect(s.grid,a,live.values(),i,sequence++,true);
                if(move==null)throw blocked(a,i,true,live.values());
                log.add(move);live.put(a.v.id(),a);
            }
            previous=s.grid;
        }
        return new Evidence(log,fixed);
    }
    private static IllegalArgumentException blocked(Car a,int i,boolean in,Collection<Car> live) {
        var blockers=new ArrayList<Long>();
        for(var b:live)if(a!=b && b.lo()<a.hi()+600 && Math.max(a.left()-b.right(),b.left()-a.right())<600)blockers.add(b.v.id());
        return new IllegalArgumentException((in?"BLOCKED_ENTRY":"BLOCKED_UNLOAD")+" visit="+i+" id="+a.v.id()+
            " x="+a.x+" z="+a.lo()+".."+a.hi()+" w="+a.v.width()+" h="+a.v.height()+" directBlockers="+blockers);
    }
}

