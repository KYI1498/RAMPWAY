package com.project.rampway.stowage.v74;

import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;

/** Lane-independent, fixed-yaw geometric path search. Not a steering model. */
public final class FreeSpaceAccess {
    public static final String POLICY=HeightZoneProfile.JOB.bind("GEOMETRIC_MONOTONE_V722");
    public record Gate(double minX,double maxX,double z) {
        public Gate { if(!Double.isFinite(minX)||!Double.isFinite(maxX)||minX>=maxX||z!=0||minX< -5800||maxX>5800)throw new IllegalArgumentException("INVALID_GATE"); }
        public static Gate defaultGate(){return new Gate(-5800,5800,0);}
    }
    public record Proof(int stop,int sequence,boolean entering,Car vehicle,Gate gate,String policy,
                        String snapshotHash,List<Point> waypoints,String digest) {
        public Proof {waypoints=List.copyOf(waypoints);}
    }
    public record Search(Proof proof,String status,int nodes,int edges,long elapsedNanos) { }
    private record Rect(double x0,double x1,double z0,double z1) { }
    private record Frontier(int node,int cursor,boolean goalTried) { }
    private FreeSpaceAccess() { }
    public static String snapshot(Collection<Car> active) { return AccessFingerprint.snapshot(active); }
    public static String digest(int stop,int sequence,boolean entering,Car car,Gate gate,String snap,List<Point> path) {
        return AccessFingerprint.digest(stop,sequence,entering,car,gate,snap,path);
    }
    static Proof proof(int stop,int sequence,boolean entering,Car car,Gate gate,Collection<Car> active,List<Point> path) {
        String snap=snapshot(active);return new Proof(stop,sequence,entering,car,gate,POLICY,snap,path,digest(stop,sequence,entering,car,gate,snap,path));
    }
    /** Recheck an approved path against the actual occupancy immediately before an unload. */
    public static void verifyRecordedUnload(int stop, int sequence, Car car, Gate gate,
                                            Collection<Car> active, List<Point> path) {
        var current = proof(stop, sequence, false, car, gate, active, path);
        FreeSpaceVerifier.verify(current, stop, sequence, false, car, gate, active);
    }
    /** Open rectangle interior is forbidden: exact contact is permitted. */
    private static boolean crosses(Point a,Point b,Rect r) {
        double low=0,high=1;double[] p={a.x(),a.z()},d={b.x()-a.x(),b.z()-a.z()},lo={r.x0,r.z0},hi={r.x1,r.z1};
        for(int i=0;i<2;i++) {
            if(d[i]==0){if(p[i]<=lo[i] || p[i]>=hi[i])return false;}
            else {double t0=(lo[i]-p[i])/d[i],t1=(hi[i]-p[i])/d[i];low=Math.max(low,Math.min(t0,t1));high=Math.min(high,Math.max(t0,t1));}
        }
        return low<high && high>0 && low<1;
    }
    private static List<Rect> blocked(Car car,Collection<Car> live,boolean transit) {
        var v=car.v();var list=new ArrayList<Rect>();
        // Casing is already expanded by its directional clearance.
        double margin=transit?0:600;
        list.add(new Rect(-(transit?800:1400)-v.width()/2d,(transit?800:1400)+v.width()/2d,
                (transit?42900:41900)-v.length()/2d,(transit?49900:50200)+v.length()/2d));
        for(var c:live)if(c.v().id()!=v.id())list.add(new Rect(c.left()-v.width()/2d-margin,c.right()+v.width()/2d+margin,c.lo()-v.length()/2d-margin,c.hi()+v.length()/2d+margin));
        return list;
    }
    private static boolean edge(Point a,Point b,Car car,List<Rect> blocks,boolean first,boolean transit) {
        var v=car.v();double dx=Math.abs(b.x()-a.x()),dz=b.z()-a.z();
        if(dz<=0 || (dx>0 && (a.z()<v.length()/2d || dz<Math.max(v.length(),2*dx))))return false;
        if(first && dx!=0)return false;
        double wall=transit?6400:5800, end=transit?50200:49600;
        double xmin=-wall+v.width()/2d,xmax=wall-v.width()/2d,top=end-v.length()/2d;
        if(a.x()<xmin||a.x()>xmax||b.x()<xmin||b.x()>xmax||b.z()>top||v.height()>HeightZoneProfile.JOB.openMaxHeightMm||v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm&&b.z()+v.length()/2d>HeightZoneProfile.JOB.heightBoundaryMm)return false;
        for(var r:blocks)if(crosses(a,b,r))return false;
        return true;
    }
    public static Search plan(int stop,int sequence,boolean entering,Car car,Gate gate,Collection<Car> active,int maxNodes,int maxEdges) {
        return search(stop,sequence,entering,car,gate,active,maxNodes,maxEdges,true,false);
    }
    /** Transit uses physical boundaries and footprints. Parking clearance is checked separately. */
    public static Search planTransit(int stop,int sequence,boolean entering,Car car,Gate gate,Collection<Car> active,int maxNodes,int maxEdges) {
        return search(stop,sequence,entering,car,gate,active,maxNodes,maxEdges,true,true);
    }
    static Search planLegacy(int stop,int sequence,boolean entering,Car car,Gate gate,Collection<Car> active,int maxNodes,int maxEdges) {
        return search(stop,sequence,entering,car,gate,active,maxNodes,maxEdges,false,false);
    }
    private static Search search(int stop,int sequence,boolean entering,Car car,Gate gate,Collection<Car> active,int maxNodes,int maxEdges,boolean directed,boolean transit) {
        long start=System.nanoTime();var v=car.v();
        if(maxNodes<2||maxEdges<1)throw new IllegalArgumentException("INVALID_BUDGET");
        if(v.width()>gate.maxX()-gate.minX())return new Search(null,"GATE_TOO_NARROW",0,0,System.nanoTime()-start);
        double min=Math.max(gate.minX()+v.width()/2d,-5800+v.width()/2d),max=Math.min(gate.maxX()-v.width()/2d,5800-v.width()/2d),half=v.length()/2d;
        var blocks=blocked(car,active,transit);var xs=new TreeSet<Double>();var zs=new TreeSet<Double>();
        // The registered gate constrains entry only. Once fully on deck, the
        // vehicle may use the entire parking width, including either side of it.
        double wall=transit?6400:5800;
        double deckMin=-wall+v.width()/2d,deckMax=wall-v.width()/2d;
        xs.add(min);xs.add(max);xs.add(deckMin);xs.add(deckMax);
        xs.add(Math.max(deckMin,Math.min(deckMax,car.x())));
        if(min<=0&&max>=0)xs.add(0d);
        zs.add(half);zs.add(car.z());
        for(var r:blocks) {
            for(double x:new double[]{r.x0,r.x1})if(x>=deckMin&&x<=deckMax)xs.add(x);
            for(double z:new double[]{r.z0,r.z1})if(z>half&&z<car.z())zs.add(z);
            // Add derived approach points before each obstacle edge. A legal lateral
            // translation needs a longitudinal run of max(vehicle length, 2*dx); using
            // only obstacle edges can omit that run-up waypoint from the monotone graph.
            if(r.z0>half&&r.z0<car.z())for(double edgeX:new double[]{r.x0,r.x1}) {
                double run=Math.max(v.length(),2*Math.abs(edgeX-car.x()));
                double approach=r.z0-run;
                if(approach>half&&approach<car.z())zs.add(approach);
            }
            double after=r.z1+v.length();
            if(after>half&&after<car.z())zs.add(after);
        }
        // Direct aligned path is a fast common case.
        double aligned=Math.max(min,Math.min(max,car.x()));var entry=new Point(aligned,-half);var inside=new Point(aligned,half);var target=new Point(car.x(),car.z());
        int edges=1;
        boolean direct=edge(entry,inside,car,blocks,true,transit);
        if(direct && !inside.equals(target)) {
            if(edges>=maxEdges)return new Search(null,"SEARCH_BUDGET_EXHAUSTED",2,edges,System.nanoTime()-start);
            edges++; direct=edge(inside,target,car,blocks,false,transit);
        }
        if(direct) {
            var path=new ArrayList<Point>();path.add(entry);path.add(inside);if(!inside.equals(target))path.add(target);if(!entering)Collections.reverse(path);
            var p=proof(stop,sequence,entering,car,gate,active,path);try{if(transit) FreeSpaceVerifier.verifyTransit(p,stop,sequence,entering,car,gate,active); else FreeSpaceVerifier.verify(p,stop,sequence,entering,car,gate,active);return new Search(p,"VALID_PLAN",path.size(),edges,System.nanoTime()-start);}catch(IllegalArgumentException ignored){}
        }
        if(edges>=maxEdges)return new Search(null,"SEARCH_BUDGET_EXHAUSTED",0,edges,System.nanoTime()-start);
        var nodes=new ArrayList<Point>();
        for(double z:zs)for(double x:xs){if(nodes.size()>=maxNodes)break;nodes.add(new Point(x,z));}
        if(nodes.size()>=maxNodes)return new Search(null,"SEARCH_BUDGET_EXHAUSTED",nodes.size(),0,System.nanoTime()-start);
        int goal=nodes.indexOf(target);if(goal<0){nodes.add(target);goal=nodes.size()-1;}
        int[] prior=new int[nodes.size()];Arrays.fill(prior,-2);var queue=new ArrayDeque<Integer>();
        if(directed) {
            // Goal-directed ordering changes exploration only. Every edge and final proof uses
            // the same swept-footprint checks as the exhaustive-order search.
            final int goalIndex=goal;
            var order=new ArrayList<Integer>();for(int i=0;i<nodes.size();i++)order.add(i);
            order.sort(Comparator.comparingDouble((Integer i)->Math.hypot(nodes.get(i).x()-target.x(),
                    nodes.get(i).z()-target.z())).thenComparingInt(i->i));
            var rank=new int[nodes.size()];for(int i=0;i<order.size();i++)rank[order.get(i)]=i;
            var open=new PriorityQueue<Frontier>(Comparator.comparingDouble((Frontier f)->rank[f.node()]+f.cursor()/16d)
                    .thenComparingInt(Frontier::node));
            for(int i=0;i<nodes.size()&&edges<maxEdges;i++) {
                var n=nodes.get(i);if(n.z()!=half || n.x()<min || n.x()>max)continue;
                edges++;if(edge(new Point(n.x(),-half),n,car,blocks,true,transit)){prior[i]=-1;open.add(new Frontier(i,0,false));}
            }
            while(!open.isEmpty() && prior[goalIndex]==-2 && edges<maxEdges) {
                var work=open.remove();int at=work.node();var a=nodes.get(at);
                if(!work.goalTried() && target.z()>a.z() && prior[goalIndex]==-2) {
                    edges++;if(edge(a,target,car,blocks,false,transit)){prior[goalIndex]=at;break;}
                }
                int cursor=work.cursor(),tested=0;
                for(;cursor<order.size() && edges<maxEdges && tested<32;cursor++) {
                    int j=order.get(cursor);
                    if(j==goalIndex || prior[j]!=-2 || nodes.get(j).z()<=a.z())continue;
                    edges++;tested++;if(edge(a,nodes.get(j),car,blocks,false,transit)){prior[j]=at;open.add(new Frontier(j,0,false));}
                }
                if(cursor<order.size())open.add(new Frontier(at,cursor,true));
            }
        } else {
        for(int i=0;i<nodes.size()&&edges<maxEdges;i++){var n=nodes.get(i);if(n.z()!=half || n.x()<min || n.x()>max)continue;var outside=new Point(n.x(),-half);edges++;if(edge(outside,n,car,blocks,true,transit)){prior[i]=-1;queue.add(i);}}
        while(!queue.isEmpty()&&prior[goal]==-2 && edges<maxEdges) {
            int at=queue.remove();var a=nodes.get(at);
            for(int j=0;j<nodes.size()&&edges<maxEdges;j++){if(prior[j]!=-2||nodes.get(j).z()<=a.z())continue;edges++;if(edge(a,nodes.get(j),car,blocks,false,transit)){prior[j]=at;queue.add(j);}}
        }
        }
        if(prior[goal]==-2)return new Search(null,edges>=maxEdges?"SEARCH_BUDGET_EXHAUSTED":"NO_PATH_FOUND",nodes.size(),edges,System.nanoTime()-start);
        var path=new ArrayList<Point>();for(int i=goal;i>=0;i=prior[i])path.add(nodes.get(i));Collections.reverse(path);path.addFirst(new Point(path.getFirst().x(),-half));if(!entering)Collections.reverse(path);
        var result=proof(stop,sequence,entering,car,gate,active,path);
        try{if(transit) FreeSpaceVerifier.verifyTransit(result,stop,sequence,entering,car,gate,active); else FreeSpaceVerifier.verify(result,stop,sequence,entering,car,gate,active);}catch(IllegalArgumentException e){return new Search(null,"ACCESS_UNVERIFIED:"+e.getMessage(),nodes.size(),edges,System.nanoTime()-start);}
        return new Search(result,"VALID_PLAN",nodes.size(),edges,System.nanoTime()-start);
    }
}
