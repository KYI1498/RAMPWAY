package com.project.rampway.stowage.v74.model;

import com.project.rampway.stowage.v74.space.FreeSpaceAccess;
import com.project.rampway.stowage.v74.space.ReservationWitness;
import com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage;

import static com.project.rampway.stowage.v74.space.ReservationWitness.check;

import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.*;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;

import static com.project.rampway.stowage.v74.voyage.LegPlanner.*;
/** Immutable fixture export; DB keys intentionally unassigned. */
public record PlacementResult(String schemaVersion,String algorithmVersion,String jobId,String voyageId,String vesselId,
 String fixtureKey,int candidateRank,String policy,String experimentMode,String scope,Map<String,Object> coordinateSystem,
 Map<String,Object> voyageMetrics,List<Departure> plans){
 public record Item(String reservationVehicleId,String vesselDeckId,double xMm,double yMm,int rotationDeg,
  Integer loadingOrder,int unloadingOrder,boolean isFixed,boolean isManuallyModified,String vehicleType,int lengthMm,
  int widthMm,int heightMm,double weightKg,int boardingStopOrder,int alightingStopOrder,double mxContributionKgM,
  double mzContributionKgM,int originalLane,List<Segment> occupied){}
 public record Departure(String planRef,int visitOrder,String portName,String nextPortName,String voyageStopId,
  String previousPlanRef,String planType,String status,int version,int revision,int totalVehicleCount,
  double totalVehicleWeightKg,double utilizationRate,double score,Map<String,Object> inputSnapshot,
  Validation validationResult,List<Item> placements){}
 public record Event(String vehicleId,String action,int eventOrder,int sequence,double weightKg,String state,
  FreeSpaceAccess.Gate gate,String policy,String snapshotHash,List<Point> waypoints,String digest){}
 public record Validation(Map<String,Object> metrics,Map<String,Object> weightSummary,Map<String,Object> constraints,
  Grid grid,List<Event> events,String proofHash,String executionState){}
 static Map<String,Object> fields(Object... a){
  var map=new LinkedHashMap<String,Object>();for(int i=0;i<a.length;i+=2)map.put((String)a[i],a[i+1]);
  return Collections.unmodifiableMap(map);
 }
 public static final Gson JSON=new GsonBuilder().serializeNulls().setPrettyPrinting().create();
 static Map<String,Object> metrics(Leg l){
  return fields("mxKgM",l.mx(),"mzKgM",l.mz(),"ew",l.ew(),"e",l.e(),"W",l.kg());
 }
 public static PlacementResult create(Fixture f,String mode,Plan base,Plan p){
  var s=p.schedule();var r=p.proof();FreeSpaceVoyage.verifyReplay(f,s,r);
  var loads=new HashMap<Long,Integer>();var unloads=new HashMap<Long,Integer>();
  var events=new ArrayList<List<Event>>();
  for(var stop:f.visits()){
   var list=new ArrayList<Event>();int on=0,off=0;
   for(var e:r.events())if(e.stop()==stop.order()){
    var v=e.vehicle().v();(e.entering()?loads:unloads).put(v.id(),e.entering()?++on:++off);
    list.add(new Event(""+v.id(),e.entering()?"LOAD":"UNLOAD",list.size()+1,e.sequence(),v.kg(),"PLANNED",
     e.gate(),e.policy(),e.snapshotHash(),e.waypoints(),e.digest()));
   }events.add(List.copyOf(list));
  }
  var constraints=fields("geometry","V681 Candidate B","deckMm",List.of(12800,50200),"parkingX",List.of(-5800,5800),
   "parkingY",List.of(6600,49600),"gapMm",600,"heightBoundaryMm",HeightZoneProfile.JOB.heightBoundaryMm,"heightLimitsMm",List.of(HeightZoneProfile.JOB.openMaxHeightMm,HeightZoneProfile.JOB.coveredMaxHeightMm),
   "casingMm",List.of(-1400,1400,41900,50200),"vehicleWeightLimitKg",175277,"usableM2",477.24,"policyHash",hash(ReservationWitness.policy()));
  var inputs=f.requests().stream().map(v->fields("reservationVehicleId",""+v.id(),"vehicleType",v.type().name(),
   "boardingStopOrder",v.board(),"alightingStopOrder",v.exit(),"weightKg",v.kg(),"lengthMm",v.length(),"widthMm",v.width(),"heightMm",v.height(),"priority",v.priority())).toList();
  var plans=new ArrayList<Departure>();String prev=null;double before=0;
  for(var stop:f.visits()){
   int i=stop.order();var frame=s.frames().get(i);var l=p.metrics().legs().get(i);double w=l.kg();
   var items=new ArrayList<Item>();double area=0;var types=new TreeMap<String,double[]>();
   for(var c:frame.cars()){
    var v=c.v();var type=types.computeIfAbsent(v.type().name(),k->new double[2]);type[0]++;type[1]+=v.kg();
    area+=v.width()*v.length()/1e6;
    items.add(new Item(""+v.id(),null,c.x(),c.z(),0,v.board()==i?loads.get(v.id()):null,unloads.get(v.id()),v.board()<i,false,
     v.type().name(),v.length(),v.width(),v.height(),v.kg(),v.board(),v.exit(),v.kg()*c.x()/1000,v.kg()*(c.z()-28100)/1000,c.originalLane(),c.occupied()));
   }
   var byType=types.entrySet().stream().map(e->fields("vehicleType",e.getKey(),"count",(int)e.getValue()[0],"weightKg",e.getValue()[1])).toList();
   double on=0,off=0;for(var e:events.get(i))if(e.action.equals("LOAD"))on+=e.weightKg;else off+=e.weightKg;
   check(Math.abs(w-before+off-on)<1e-6,"CONSERVATION");
   var weights=fields("totalVehicleWeightKg",w,"vehicleWeightLimitKg",175277,"remainingWeightKg",175277-w,
    "weightUtilizationPercent",100*w/175277,"portWeightKg",l.leftKg(),"starboardWeightKg",w-l.leftKg(),
    "bowWeightKg",l.bowKg(),"sternWeightKg",w-l.bowKg(),"weightByVehicleType",byType,"boardingWeightKg",on,
    "alightingWeightKg",off,"retainedWeightKg",before-off,"vehicleCenterOfMass",fields("xMm",w==0?null:l.mx()*1000/w,"yMm",w==0?null:28100+l.mz()*1000/w));
   var lb=lower(f.requests(),i,List.of());var met=new LinkedHashMap<>(metrics(l));met.put("baseline",metrics(base.metrics().legs().get(i)));
   met.put("ewLowerBound",lb.ew());met.put("target",lb.target());met.put("excess",Math.max(0,l.ew()-lb.target()));
   var val=new Validation(Collections.unmodifiableMap(met),weights,constraints,frame.grid(),events.get(i),hash(events.get(i)),"PROJECTED");
   String ref=mode+"/"+s.fingerprint()+"/"+i;
   plans.add(new Departure(ref,i,""+stop.port(),i+1<f.visits().size()?""+f.visits().get(i+1).port():null,null,prev,"AUTO","DRAFT",1,1,
    items.size(),w,area*100/477.24,Math.round(l.ew()*1e6)/1e4,fields("fixtureHash",f.fingerprint(),"initialFixed",List.of(),
     "reservations",inputs,"parentPlanRef",prev,"geometryPolicy",constraints),val,List.copyOf(items)));
   prev=ref;before=w;
  }
  var score=p.metrics().score();
  return new PlacementResult("1.0","V7.2.3",null,null,null,f.name()+"/"+f.profile()+"/"+f.fingerprint(),1,
   Policy.PER_LEG_EW_PROTECTED.name(),mode,"GEOMETRIC_ACCESS_ONLY",
   fields("unit","mm","anchor","CENTER","xAxis","PORT_NEGATIVE_STARBOARD_POSITIVE","yAxis","BOW_TO_STERN",
    "engineAxisMapping",fields("x_mm","x","y_mm","z"),"rotationDeg",0,"momentUnit","kg.m","balanceOriginMm",List.of(0,28100),
    "weightSplit","VEHICLE_CENTER_HALF_ON_AXIS","areaVersion","V681-footprint"),
   fields("maxEw",score.peak(),"meanEw",score.mean(),"legs",plans.size()-1,"scheduleHash",s.fingerprint(),"score",score,
    "baseline",base.metrics().score(),"source",p.source()),List.copyOf(plans));
 }
 public void verify(Fixture f,Plan base){
  var manifest=new HashMap<String,Vehicle>();for(var v:f.requests())manifest.put(""+v.id(),v);
  var frames=new ArrayList<Frame>();var log=new ArrayList<FreeSpaceAccess.Proof>();var live=new HashMap<String,Car>();
  for(var dep:plans){
   var val=dep.validationResult;var cars=new ArrayList<Car>();var next=new HashMap<String,Car>();
   for(var item:dep.placements){
    var c=new Car(manifest.get(item.reservationVehicleId),item.xMm,item.yMm,item.originalLane,item.occupied);
    cars.add(c);next.put(item.reservationVehicleId,c);
   }
   frames.add(new Frame(val.grid,cars));
   for(var e:val.events){
    boolean in=e.action.equals("LOAD");var c=(in?next:live).get(e.vehicleId);
    log.add(new FreeSpaceAccess.Proof(dep.visitOrder,e.sequence,in,c,e.gate,e.policy,e.snapshotHash,e.waypoints,e.digest));
   }live=next;
  }
  var s=new Schedule(frames);var r=new FreeSpaceVoyage.Replay(f.fingerprint(),s.fingerprint(),log,"VALID_PLAN",log.size(),0,0);
  var rebuilt=create(f,experimentMode,base,new Plan(s,r,value(s),voyageMetrics.get("source").toString()));
  check(JSON.toJsonTree(this).equals(JSON.toJsonTree(rebuilt)),"DTO_ROUND_TRIP");
 }
}

