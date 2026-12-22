package com.project.rampway.stowage.v74.voyage;


import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.model.PlacementResult;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;
import static com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage.*;

import static com.project.rampway.stowage.v74.voyage.OperationalVoyage.*;
/** Operational extension of the original placement contract. */
public final class Output73 {
 static final Gson JSON=PlacementResult.JSON;
 public record Operation(String scenarioId,int visitOrder,String planRef,long stateRevision,String parentSnapshotHash,
  String currentSnapshotHash,String phase,String readiness,String witnessHash,String source,List<String> plannedVehicleIds,
  List<String> confirmedOnboardIds,List<String> retainedIds,List<String> newlyBoardedIds,List<String> confirmedUnloadedIds,
  List<String> noShowIds,List<String> unavailableIds,List<String> walkInAcceptedIds,List<String> walkInRejectedIds,List<String> pendingIds){}
 static List<String> decisions(Snapshot snap,String prefix){
  return snap.decisions().stream().filter(d->d.status().startsWith(prefix)).map(Decision::vehicleId).toList();
 }
 static JsonObject request(Vehicle v){
  var r=JSON.toJsonTree(v).getAsJsonObject();r.remove("id");r.addProperty("reservationVehicleId",""+v.id());
  r.add("vehicleType",r.remove("type"));r.add("boardingStopOrder",r.remove("board"));r.add("alightingStopOrder",r.remove("exit"));
  for(var name:List.of("width","length","height"))r.add(name+"Mm",r.remove(name));
  r.add("weightKg",r.remove("kg"));return r;
 }
 public static JsonObject result(String id,OperationalVoyage voyage,LegPlanner.Plan base,LegPlanner.Plan p,boolean comparable){
  var f=voyage.effective();var dto=PlacementResult.create(f,"BLIND",base,p);
  var root=JSON.toJsonTree(dto).getAsJsonObject();
  root.addProperty("schemaVersion","1.2");root.addProperty("algorithmVersion","V7.3.1");root.addProperty("scenarioId",id);
  root.addProperty("policy","CURRENT_EW_WITH_CONTINUATION");root.addProperty("originalManifestHash",voyage.original.fingerprint());
  root.addProperty("baselineComparable",comparable);
  if(!comparable)root.getAsJsonObject("voyageMetrics").remove("baseline");
  String previous=null;
  for(var snap:voyage.snapshots()){
   int i=snap.stop();var d=root.getAsJsonArray("plans").get(i).getAsJsonObject();
   String ref=id+"/"+i+"/"+snap.revision()+"/"+snap.digest();
   d.addProperty("planRef",ref);d.addProperty("previousPlanRef",previous);d.addProperty("revision",snap.revision());
   var in=d.getAsJsonObject("inputSnapshot");in.addProperty("parentPlanRef",previous);previous=ref;
   in.addProperty("fixtureHash",voyage.original.fingerprint());in.addProperty("manifestRevisionHash",hash(snap.manifest()));
   in.add("reservations",JSON.toJsonTree(snap.manifest().stream().map(Output73::request).toList()));
   var v=d.getAsJsonObject("validationResult");if(!comparable)v.getAsJsonObject("metrics").remove("baseline");
   v.addProperty("executionState","ACTUAL_CONFIRMED");v.addProperty("weightSource","CONFIRMED_LEDGER");
   var plannedEvents=new JsonArray();double board=0,offKg=0;
   for(var e:voyage.issued())if(e.stop()==i){
    var a=e.vehicle().v();
    if(e.entering())board+=a.kg();else offKg+=a.kg();
    plannedEvents.add(JSON.toJsonTree(new PlacementResult.Event(""+a.id(),e.entering()?"LOAD":"UNLOAD",plannedEvents.size()+1,e.sequence(),a.kg(),"PLANNED",e.gate(),e.policy(),e.snapshotHash(),e.waypoints(),e.digest())));
   }
   var on=new ArrayList<String>();var off=new ArrayList<String>();
   for(var elem:v.getAsJsonArray("events")){
    var e=elem.getAsJsonObject();var t=voyage.confirmations().get(e.get("sequence").getAsInt());
    e.addProperty("state","CONFIRMED");e.addProperty("eventId",t.eventId());e.addProperty("stop",i);
    e.addProperty("proofHash",t.proofHash());e.addProperty("revision",t.revision());e.add("timestamp",JsonNull.INSTANCE);
    (t.action().equals("LOAD")?on:off).add(t.vehicleId());
   }
   v.addProperty("proofHash",hash(v.get("events")));
   var retained=new ArrayList<String>();for(var elem:d.getAsJsonArray("placements")){
    var car=elem.getAsJsonObject();if(car.get("isFixed").getAsBoolean())retained.add(car.get("reservationVehicleId").getAsString());
    car.addProperty("boardingState","CONFIRMED");car.add("confirmedWeightKg",car.get("weightKg"));car.add("plannedWeightKg",car.get("weightKg"));
   }
   var projected=new JsonObject();projected.addProperty("executionState","PROJECTED");projected.addProperty("status","DRAFT");
   projected.add("events",plannedEvents);var pw=v.getAsJsonObject("weightSummary").deepCopy();
   pw.addProperty("boardingWeightKg",board);pw.addProperty("alightingWeightKg",offKg);
   pw.addProperty("retainedWeightKg",IncrementalPlanner.score(snap.planned()).kg()-board);projected.add("weightSummary",pw);
   projected.addProperty("weightSource","ISSUED_PATHS");
   projected.addProperty("totalVehicleCount",snap.planned().cars().size());projected.addProperty("totalVehicleWeightKg",IncrementalPlanner.score(snap.planned()).kg());
   projected.addProperty("frameHash",hash(snap.planned()));d.add("projected",projected);
   var op=new Operation(id,i,ref,snap.revision(),snap.parent(),snap.digest(),snap.phase(),"READY",snap.witness(),snap.source(),
    snap.planned().ids().stream().map(String::valueOf).toList(),snap.actual().ids().stream().map(String::valueOf).toList(),
    retained,on,off,decisions(snap,"NO_SHOW"),decisions(snap,"BOARDING_UNAVAILABLE"),decisions(snap,"ACCEPTED"),decisions(snap,"REJECTED"),List.of());
   d.add("operation",JSON.toJsonTree(op));
   var decisions=new JsonArray();
   for(var decision:snap.decisions()){
    var row=JSON.toJsonTree(decision).getAsJsonObject();row.add("request",request(decision.request()));decisions.add(row);
   }
   d.add("admissionDecisions",decisions);
  }
  var meta=HeightZoneProfile.JOB.metadata();
  meta.entrySet().forEach(x->root.add(x.getKey(),x.getValue()));
  for(var item:root.getAsJsonArray("plans")){
   var dep=item.getAsJsonObject();var validation=dep.getAsJsonObject("validationResult");
   for(var target:List.of(validation.getAsJsonObject("constraints"),dep.getAsJsonObject("inputSnapshot").getAsJsonObject("geometryPolicy"),
     dep.getAsJsonObject("operation"),dep.getAsJsonObject("projected"),dep)){
    meta.entrySet().forEach(x->target.add(x.getKey(),x.getValue()));
   }
   for(var target:List.of(validation,dep.getAsJsonObject("projected")))for(var event:target.getAsJsonArray("events"))
    meta.entrySet().forEach(x->event.getAsJsonObject().add(x.getKey(),x.getValue()));
   var metrics=validation.getAsJsonObject("metrics");
   int i=dep.get("visitOrder").getAsInt();
   var leg=p.metrics().legs().get(i);
   metrics.addProperty("normalizedX",Math.abs(leg.mx())/(6.4*175277));
   metrics.addProperty("normalizedZ",Math.abs(leg.mz())/(22.1*175277));
   metrics.addProperty("fixedLowerBound",LegPlanner.lower(f.requests(),i,p.schedule().frames().get(i).cars().stream().filter(c->c.v().board()<i).toList()).ew());
  }
  return root;
 }
}
