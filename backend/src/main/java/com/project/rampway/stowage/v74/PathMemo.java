package com.project.rampway.stowage.v74;

import java.util.*;
import com.project.rampway.stowage.v74.ZonePlan.Car;

/** Bounded, per-replay cache. Exact occupancy and budgets are part of the key. */
final class PathMemo {
    private record Shape(double x,double z,int length,int width,int height) {}
    private record Key(int stop,boolean entering,Shape car,FreeSpaceAccess.Gate gate,List<Shape> obstacles,
                       int maxNodes,int maxEdges,String policy) {}
    private record RouteKey(int stop,boolean entering,Shape car,FreeSpaceAccess.Gate gate,int maxNodes,int maxEdges,String policy) {}
    record Pose(long vehicleId,double xMm,double zMm,int lengthMm,int widthMm,int heightMm) {}
    record FailureSample(int stop,int sequence,long vehicleId,boolean entering,String status,int nodes,int edges,
                         boolean cacheHit,List<Pose> atStopStart,List<Pose> atAttempt,List<Long> releasedAtStop) {}
    record Stats(long requests,long searches,long cacheHits,long verifiedRouteHits,long rejectedRoutes,long repeatedStates,long searchedNodes,long searchedEdges,
                 long avoidedNodes,long avoidedEdges,boolean trackingTruncated,List<FailureSample> failures,
                 FailureSample lastFailure) {}
    private final boolean enabled,diagnostics,directed;
    private final int capacity;
    private final LinkedHashMap<Key,FreeSpaceAccess.Search> cache=new LinkedHashMap<>(64,.75f,true);
    private final LinkedHashMap<RouteKey,List<ZonePlan.Point>> routes=new LinkedHashMap<>(64,.75f,true);
    private final Set<Key> seen=new HashSet<>();
    private final List<FailureSample> failures=new ArrayList<>();
    private FailureSample lastFailure;
    private long requests,searches,hits,routeHits,rejectedRoutes,repeats,nodes,edges,avoidedNodes,avoidedEdges;
    private boolean truncated;
    PathMemo(boolean enabled,boolean diagnostics,int capacity) {
        this(enabled,diagnostics,capacity,true);
    }
    PathMemo(boolean enabled,boolean diagnostics,int capacity,boolean directed) {
        if(capacity<1)throw new IllegalArgumentException("INVALID_CACHE_CAPACITY");
        this.enabled=enabled;this.diagnostics=diagnostics;this.capacity=capacity;this.directed=directed;
    }
    private static List<Pose> poses(Collection<Car> cars) {
        return cars.stream().sorted(Comparator.comparingLong(c->c.v().id()))
                .map(c->new Pose(c.v().id(),c.x(),c.z(),c.v().length(),c.v().width(),c.v().height())).toList();
    }
    private static Shape shape(Car c) {
        return new Shape(c.x(),c.z(),c.v().length(),c.v().width(),c.v().height());
    }
    FreeSpaceAccess.Search plan(int stop,int sequence,boolean entering,Car car,FreeSpaceAccess.Gate gate,
                               Collection<Car> live,int maxNodes,int maxEdges,List<FreeSpaceAccess.Proof> prefix) {
        var active=live.stream().sorted(Comparator.comparingLong(c->c.v().id())).toList();
        var ids=new HashSet<Long>();for(var c:active)if(!ids.add(c.v().id()))throw new IllegalArgumentException("DUPLICATE_OCCUPANCY");
        // The planner uses footprints, height and the gate. Identity is rebound in the
        // proof and independently verified against the complete live snapshot.
        var obstacles=active.stream().filter(c->c.v().id()!=car.v().id()).map(PathMemo::shape)
                .sorted(Comparator.comparingDouble(Shape::x).thenComparingDouble(Shape::z)
                        .thenComparingInt(Shape::length).thenComparingInt(Shape::width).thenComparingInt(Shape::height)).toList();
        var key=new Key(stop,entering,shape(car),gate,obstacles,maxNodes,maxEdges,FreeSpaceAccess.POLICY);
        var routeKey=new RouteKey(stop,entering,shape(car),gate,maxNodes,maxEdges,FreeSpaceAccess.POLICY);
        requests++;
        if(diagnostics) {
            if(seen.contains(key))repeats++;
            else if(seen.size()<100_000)seen.add(key);else truncated=true;
        }
        var cached=enabled?cache.get(key):null;
        FreeSpaceAccess.Search result;
        if(cached!=null) {
            hits++;avoidedNodes+=cached.nodes();avoidedEdges+=cached.edges();
            if(cached.proof()!=null) {
                var rebound=FreeSpaceAccess.proof(stop,sequence,entering,car,gate,active,cached.proof().waypoints());
                FreeSpaceVerifier.verify(rebound,stop,sequence,entering,car,gate,active);
                result=new FreeSpaceAccess.Search(rebound,cached.status(),0,0,0);
            } else result=new FreeSpaceAccess.Search(null,cached.status(),0,0,0);
        } else if(enabled && routes.containsKey(routeKey)) {
            var candidate=FreeSpaceAccess.proof(stop,sequence,entering,car,gate,active,routes.get(routeKey));
            try {
                FreeSpaceVerifier.verify(candidate,stop,sequence,entering,car,gate,active);
                routeHits++;hits++;result=new FreeSpaceAccess.Search(candidate,"VALID_PLAN",0,0,0);
            } catch(IllegalArgumentException invalid) {
                rejectedRoutes++;result=runSearch(stop,sequence,entering,car,gate,active,maxNodes,maxEdges);
                nodes+=result.nodes();edges+=result.edges();searches++;
            }
            remember(key,routeKey,result);
        } else {
            searches++;result=runSearch(stop,sequence,entering,car,gate,active,maxNodes,maxEdges);
            nodes+=result.nodes();edges+=result.edges();
            remember(key,routeKey,result);
        }
        if(diagnostics && result.proof()==null) {
            var start=new TreeMap<Long,Car>();active.forEach(c->start.put(c.v().id(),c));
            var released=new ArrayList<Long>();
            for(var event:prefix.reversed())if(event.stop()==stop) {
                var prior=event.vehicle();
                if(event.entering())start.remove(prior.v().id());
                else {start.put(prior.v().id(),prior);released.add(prior.v().id());}
            }
            Collections.reverse(released);
            lastFailure=new FailureSample(stop,sequence,car.v().id(),entering,result.status(),
                    cached!=null?cached.nodes():result.nodes(),cached!=null?cached.edges():result.edges(),cached!=null,
                    poses(start.values()),poses(active),List.copyOf(released));
            if(failures.size()<100 && (cached==null || failures.stream().noneMatch(f->f.stop()==stop
                    && f.vehicleId()==car.v().id() && f.entering()==entering && f.atAttempt().equals(poses(active)))))
                failures.add(lastFailure);
        }
        return result;
    }
    private FreeSpaceAccess.Search runSearch(int stop,int sequence,boolean entering,Car car,FreeSpaceAccess.Gate gate,
                                             List<Car> active,int maxNodes,int maxEdges) {
        return directed?FreeSpaceAccess.plan(stop,sequence,entering,car,gate,active,maxNodes,maxEdges):
                FreeSpaceAccess.planLegacy(stop,sequence,entering,car,gate,active,maxNodes,maxEdges);
    }
    private void remember(Key key,RouteKey routeKey,FreeSpaceAccess.Search result) {
        if(!enabled)return;
        cache.put(key,result);
        if(cache.size()>capacity)cache.remove(cache.keySet().iterator().next());
        if(result.proof()!=null) {
            routes.put(routeKey,result.proof().waypoints());
            if(routes.size()>capacity)routes.remove(routes.keySet().iterator().next());
        }
    }
    Stats stats() {
        return new Stats(requests,searches,hits,routeHits,rejectedRoutes,repeats,nodes,edges,avoidedNodes,avoidedEdges,truncated,
                List.copyOf(failures),lastFailure);
    }
}
