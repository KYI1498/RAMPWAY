package com.project.rampway.stowage.v74.voyage;

import com.project.rampway.stowage.v74.space.ReservationWitness;
import java.util.*;
import java.math.*;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;

/** Exact decimal accumulation. Buckets order exploration only. */
public final class StabilityScore {
 public static final boolean enabled=JointPlacementSearch.MODE.name().endsWith("_STABLE");
 static final double EW=1e-10, MOM=1e-6;
 static final ThreadLocal<long[]> timer=ThreadLocal.withInitial(()->new long[1]);
 public static Leg sum(Collection<Car> cars){
  long start=System.nanoTime();
  var w=BigDecimal.ZERO;var x=w;var z=w;var left=w;var bow=w;
  var ordered=new TreeMap<Long,Car>();
  for(var c:cars){
   if(c==null||c.v()==null||!Double.isFinite(c.v().kg())||c.v().kg()<=0||c.v().kg()>175277||
      !(Math.abs(c.x())<=5800&&c.z()>=6600&&c.z()<=49600)||ordered.put(c.v().id(),c)!=null)
    throw new IllegalArgumentException("INVALID_SCORE_INPUT");
  }
  for(var c:ordered.values()){
   var m=BigDecimal.valueOf(c.v().kg()); w=w.add(m);
   x=x.add(m.multiply(BigDecimal.valueOf(c.x())));
   z=z.add(m.multiply(BigDecimal.valueOf(c.z()).subtract(BigDecimal.valueOf(28100))));
   var half=m.multiply(BigDecimal.valueOf(.5));
   if(c.x()<=0)left=left.add(c.x()==0?half:m);
   if(c.z()<=28100)bow=bow.add(c.z()==28100?half:m);
  }
  var l=new Leg(w.doubleValue(),x.movePointLeft(3).doubleValue(),z.movePointLeft(3).doubleValue(),left.doubleValue(),bow.doubleValue());
  timer.get()[0]+=System.nanoTime()-start;
  return l;
 }
 static long bucket(double v,double unit){
  if(!(v>=0&&v/unit<0x1p63))throw new IllegalArgumentException("BUCKET");
  return (long)Math.floor(v/unit);
 }
 static final Comparator<Leg> order=Comparator.comparingLong((Leg l)->bucket(l.ew(),EW))
   .thenComparingLong(l->bucket(Math.abs(l.mx()),MOM)).thenComparingLong(l->bucket(Math.abs(l.mz()),MOM));
 static String key(Leg l){return bucket(l.ew(),EW)+"/"+bucket(Math.abs(l.mx()),MOM)+"/"+bucket(Math.abs(l.mz()),MOM);}
 static int compare(Leg a,Leg b){
  if(!enabled)return IncrementalPlanner.rank.compare(a,b);
  return decision(a.ew()-b.ew(),Math.abs(a.mx())-Math.abs(b.mx()),Math.abs(a.mz())-Math.abs(b.mz()));
 }
 static int decision(double e,double x,double z){
  if(!Double.isFinite(e+x+z))throw new IllegalArgumentException();
  if(e < -EW)return -1;if(e>=EW)return 1;
  if(x < -MOM)return -2;if(x>=MOM)return 2;
  return z < -MOM?-3:z>MOM?3:0;
 }
 static String pose(Frame f){return ReservationWitness.hash(f.cars().stream().sorted(Comparator.comparingLong(c->c.v().id())).toList());}
}
