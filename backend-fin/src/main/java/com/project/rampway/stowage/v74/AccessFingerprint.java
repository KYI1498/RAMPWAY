package com.project.rampway.stowage.v74;
import java.util.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
/** Shared canonical identity encoding; contains no route search or collision decision. */
public final class AccessFingerprint {
 // POLICY carries the immutable geometry key in both the active snapshot and the path digest.
 private AccessFingerprint() { }
 public static String snapshot(Collection<Car> active) {
  var seen=new HashSet<Long>();var rows=new ArrayList<String>();
  for(var c:active){if(!seen.add(c.v().id()))throw new IllegalArgumentException("DUPLICATE_OCCUPANCY");rows.add(c.v().toString()+"/"+c.signature());}
  Collections.sort(rows);return ReservationWitness.hash(FreeSpaceAccess.POLICY+"/"+rows);
 }
 public static String digest(int stop,int sequence,boolean entering,Car car,FreeSpaceAccess.Gate gate,String snap,List<Point> path) {
  return ReservationWitness.hash(FreeSpaceAccess.POLICY+"/"+stop+"/"+sequence+"/"+entering+"/"+car.v()+"/"+car.signature()+"/"+gate+"/"+snap+"/"+path);
 }
}
