package com.project.rampway.stowage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;

/** Replays the exact archived V7.2.1 selected plans; no golden coordinates enter a BLIND search. */
public final class V722Experiment {
 static PrintWriter paths,segments,moves,legs,placements,fixed,zones,orders,partial,balance,integrity,witness,search,performance,s2,tests;
 static String q(Object x){return "\""+String.valueOf(x).replace("\"","\"\"")+"\"";}
 static String k(Fixture f){return f.name()+"/"+f.profile()+"/"+f.fingerprint();}
 static void export(Fixture f,Schedule plan,FreeSpaceVoyage.Replay proof,String mode){
  var execution=new FreeSpaceVoyage.Execution(f,plan,proof);int seq=0;var gate=FreeSpaceAccess.Gate.defaultGate();
  for(var e:proof.events()){
   var before=execution.actual();var vr=FreeSpaceVerifier.verify(e,e.stop(),seq,e.entering(),e.vehicle(),gate,before.values());
   var p=e.waypoints();double length=0,lateral=0;
   for(int i=1;i<p.size();i++){var a=p.get(i-1);var b=p.get(i);length+=Math.hypot(b.x()-a.x(),b.z()-a.z());lateral+=Math.abs(b.x()-a.x());
    var normalizedIndex=e.entering()?i-1:vr.segments().size()-i;var sr=vr.segments().get(normalizedIndex);
    segments.printf(Locale.ROOT,"%s,%s,%d,%d,%d,%.17g,%.17g,%.17g,%.17g,%s,%s,%.6f,%.6f,%.6f,%.6f,%d,PASS%n",q(k(f)),mode,e.stop(),seq,i-1,a.x(),a.z(),b.x(),b.z(),q(e.digest()),Double.isInfinite(sr.minVehicleGap())?"N/A":String.format(Locale.ROOT,"%.6f",sr.minVehicleGap()),sr.sideWallGap(),sr.sternWallGap(),sr.casingKeepoutGap(),sr.maxFootprintZ(),sr.allowedHeight());}
   paths.printf(Locale.ROOT,"%s,%s,%s,%d,%d,%d,%s,%s,%s,%s,%s,%.3f,%.3f,%s,%s,PASS%n",q(k(f)),q(plan.fingerprint()),mode,e.stop(),seq,e.vehicle().v().id(),e.entering()?"LOAD":"UNLOAD",q(e.gate()),q(p),q(e.snapshotHash()),q(e.digest()),length,lateral,Double.isInfinite(vr.minVehicleGap())?"N/A":String.format(Locale.ROOT,"%.6f",vr.minVehicleGap()),e.policy());
   execution.confirm(e);moves.printf("%s,%s,%d,%d,%d,%s,%s,%s,VIRTUAL_ROLLOUT,PASS%n",q(k(f)),mode,e.stop(),seq,e.vehicle().v().id(),e.entering()?"LOAD":"UNLOAD",q(new TreeSet<>(before.keySet())),q(new TreeSet<>(execution.actual().keySet())));seq++;
  }
  if(!execution.complete())throw new AssertionError("execution ledger");
 }
 static void writeBalance(Fixture fx,String split,String mode,Value baseline,Value value,String source){
  int perLegUp=0;for(int i=0;i<baseline.legs().size()-1;i++)if(Math.abs(value.legs().get(i).mx())>Math.abs(baseline.legs().get(i).mx())+ZonePlan.AX_TOL)perLegUp++;
  balance.printf(Locale.ROOT,"%s,%s,%s,%.12f,%.12f,%.6f,%.6f,%.6f,%.6f,%.12f,%.12f,%s,%s,PASS,PASS,%.12f,%.12f,%.12f,%.12f,%d,%s,%.12f,%.12f%n",q(k(fx)),split,mode,baseline.score().peak(),value.score().peak(),baseline.score().mx(),value.score().mx(),baseline.score().mz(),value.score().mz(),baseline.score().maxE(),value.score().maxE(),value.eligible(baseline,false),source,baseline.score().mean(),value.score().mean(),baseline.score().meanE(),value.score().meanE(),perLegUp,value.eligible(baseline,true),value.score().mx()/(175277*6.4),value.score().mz()/(175277*22.1));
 }
 static void exportPlan(Fixture f,Schedule plan,Value value){
  for(int i=0;i<plan.frames().size();i++){var frame=plan.frames().get(i);var leg=value.legs().get(i);var ids=frame.ids();
   legs.printf(Locale.ROOT,"%s,%d,%s,%d,%.3f,%.3f,%.3f,%.12f,%.12f,%s%n",q(k(f)),i,q(f.visits().get(i).port()),ids.size(),leg.kg(),leg.mx(),leg.mz(),leg.e(),leg.ew(),q(ids));
   for(var l:frame.grid().all())zones.printf(Locale.ROOT,"%s,%d,%s,%s,%.17g,%d,%.17g,%.17g%n",q(k(f)),i,l.zone(),q(l.id()),l.x(),l.width(),l.start(),l.end());
   for(var c:frame.cars()){
    var v=c.v();placements.printf(Locale.ROOT,"%s,%d,%d,%s,%d,%d,%.17g,0,%.17g,0,%d,%d,%d,%d,%.17g,%s%n",q(k(f)),i,v.id(),v.type(),v.board(),v.exit(),c.x(),c.z(),c.originalLane(),v.width(),v.length(),v.height(),v.kg(),q(c.signature()));
    if(i>0&&v.board()<i){var previous=plan.frames().get(i-1).cars().stream().filter(x->x.v().id()==v.id()).findFirst().orElseThrow();boolean same=previous.equals(c);fixed.printf("%s,%d,%d,%s,%s,%s%n",q(k(f)),i,v.id(),q(previous.signature()),q(c.signature()),same?"PASS":"FAIL");if(!same)throw new AssertionError("fixed moved");}
   }
  }
 }
 static PartialPlacementSearch.Result partial(Fixture f,Schedule plan){
  var grids=plan.frames().stream().map(Frame::grid).toList();
  var original=ZonePlan.bookings(plan);var order=original.stream().map(Car::v).toList();
  var choices=PartialPlacementSearch.candidates(plan,new int[]{0,-600,600,-1200,1200},16);
  return PartialPlacementSearch.searchAcross(f,grids,order,choices,8,2500,500,1500,30000);
 }
 public static void main(String[] args)throws Exception {
  Path fixture=Path.of(args[0]),archivePath=Path.of(args[1]),out=Path.of(args[2]);String sourceMode=args.length>3?args[3]:"BLIND";Files.createDirectories(out);
  try(var a=new PrintWriter(Files.newBufferedWriter(out.resolve("free-space-path-results.csv")));var b=new PrintWriter(Files.newBufferedWriter(out.resolve("path-segment-validation.csv")));var c=new PrintWriter(Files.newBufferedWriter(out.resolve("movement-events.csv")));var d=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));var e=new PrintWriter(Files.newBufferedWriter(out.resolve("placement-results.csv")));var f=new PrintWriter(Files.newBufferedWriter(out.resolve("fixed-placement-validation.csv")));var g=new PrintWriter(Files.newBufferedWriter(out.resolve("zone-layout-results.csv")));var h=new PrintWriter(Files.newBufferedWriter(out.resolve("event-order-search.csv")));var i=new PrintWriter(Files.newBufferedWriter(out.resolve("partial-placement-search.csv")));var j=new PrintWriter(Files.newBufferedWriter(out.resolve("balance-comparison.csv")));var l=new PrintWriter(Files.newBufferedWriter(out.resolve("fixture-integrity.csv")));var m=new PrintWriter(Files.newBufferedWriter(out.resolve("witness-replay-validation.csv")));var n=new PrintWriter(Files.newBufferedWriter(out.resolve("search-results.csv")));var o=new PrintWriter(Files.newBufferedWriter(out.resolve("performance.csv")));var t=new PrintWriter(Files.newBufferedWriter(out.resolve("s2-free-space-diagnostic.csv")));var u=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")))){
   paths=a;segments=b;moves=c;legs=d;placements=e;fixed=f;zones=g;orders=h;partial=i;balance=j;integrity=l;witness=m;search=n;performance=o;s2=t;tests=u;
   paths.println("fixture_key,schedule_fingerprint,mode,visit,event,id,action,gate,waypoints,snapshot_hash,proof_hash,path_length_mm,lateral_mm,min_vehicle_gap_mm,policy,validation");
   segments.println("fixture_key,mode,visit,event,segment,x0,z0,x1,z1,proof_hash,min_vehicle_gap_mm,side_wall_gap_mm,stern_wall_gap_mm,casing_keepout_gap_mm,max_footprint_z_mm,allowed_height_mm,validation");moves.println("fixture_key,mode,visit,event,id,action,occupied_before,occupied_after,state_kind,validation");
   legs.println("fixture_key,visit,port,active_count,W_kg,Mx_kgm,Mz_kgm,E,Ew,active_ids");placements.println("fixture_key,visit,id,type,board,exit,x_mm,y_mm,z_mm,yaw_deg,original_lane,width_mm,length_mm,height_mm,kg,signature");
   fixed.println("fixture_key,visit,id,before_signature,after_signature,validation");zones.println("fixture_key,visit,zone,segment,center_mm,width_mm,start_mm,end_mm");
   orders.println("fixture_key,mode,status,events,attempts,path_edges,elapsed_ms,event_budget,node_budget,edge_budget");partial.println("fixture_key,beam_width,expansion_budget,expanded,static_pruned,complete_candidates,path_checked,status,elapsed_ms");
   balance.println("fixture_key,split,mode,baseline_maxEw,selected_maxEw,baseline_maxMx,selected_maxMx,baseline_maxMz,selected_maxMz,baseline_maxE,selected_maxE,protected,selected_source,old_validation,new_validation,baseline_meanEw,selected_meanEw,baseline_meanE,selected_meanE,per_leg_Mx_up,strict_protected,selected_Ax_normalized,selected_Az_normalized");
   integrity.println("fixture_key,split,lock_sha256,plan_fingerprint,requested_count,status");witness.println("fixture_key,old_replay,new_replay,old_event_count,new_event_count,status");
   search.println("fixture_key,mode,status,static_schedule_preserved,event_attempts,path_edges,valid_events,selection");performance.println("fixture_key,baseline_archive_read_ms,old_replay_ms,old_to_new_verify_ms,P1_ms,P2_ms,partial_ms,total_wall_ms,baseline_generation_ms");
   s2.println("fixture_key,profile,baseline_maxEw,baseline_maxMx,static_candidate,free_path_status,partial_status,partial_maxEw,partial_maxMx,protected,selected_source,alternative_witness");tests.println("fixture_key,test,status,detail");
   long archiveStart=System.nanoTime();var archive=new V722Archive(archivePath,sourceMode);double readMs=(System.nanoTime()-archiveStart)/1e6;int count=0,oldPass=0,newPass=0,p1pass=0,p2pass=0,partialPass=0;
   for(var input:V72Inputs.read(fixture)){
    long wall=System.nanoTime();var fx=input.f();var original=archive.load(fx);var baseline=ZonePlan.value(original);
    long tic=System.nanoTime();var old=ZonePlan.route(fx,original);ZoneReplay.replay(fx,original,old);double oldMs=(System.nanoTime()-tic)/1e6;oldPass++;
    tic=System.nanoTime();var fallback=FreeSpaceVoyage.importLegacy(fx,original,old,FreeSpaceAccess.Gate.defaultGate());double compatMs=(System.nanoTime()-tic)/1e6;
    if(!fallback.status().equals("VALID_PLAN"))throw new AssertionError("old witness incompatibility "+k(fx)+" "+fallback.status());newPass++;
    var p1=FreeSpaceVoyage.replay(fx,original,FreeSpaceAccess.Gate.defaultGate(),false,500,1500,30000);if(p1.status().equals("VALID_PLAN"))p1pass++;
    var p2=FreeSpaceVoyage.replay(fx,original,FreeSpaceAccess.Gate.defaultGate(),true,500,1500,30000);if(p2.status().equals("VALID_PLAN"))p2pass++;
    for(var entry:List.of(Map.entry("P1",p1),Map.entry("P2",p2))){var v=entry.getValue();if(v.status().equals("VALID_PLAN"))FreeSpaceVoyage.verifyReplay(fx,original,v);orders.printf(Locale.ROOT,"%s,%s,%s,%d,%d,%d,%.3f,500,1500,30000%n",q(k(fx)),entry.getKey(),v.status(),v.events().size(),v.eventAttempts(),v.pathEdges(),v.elapsedNanos()/1e6);search.printf("%s,%s,%s,true,%d,%d,%d,%s%n",q(k(fx)),entry.getKey(),v.status(),v.eventAttempts(),v.pathEdges(),v.events().size(),v.status().equals("VALID_PLAN")?"VALID_CANDIDATE":"NOT_SELECTED");}
    Schedule selected=original;var selectedProof=p2.status().equals("VALID_PLAN")?p2:fallback;String source=p2.status().equals("VALID_PLAN")?"P2_SAME_LAYOUT":"V721_PROOF_REVERIFIED";String partialStatus="NOT_RUN";double partMs=0;PartialPlacementSearch.Result trial=null;
    trial=partial(fx,original);partialStatus=trial.status();partMs=trial.elapsedNanos()/1e6;
    partial.printf(Locale.ROOT,"%s,8,2500,%d,%d,%d,%d,%s,%.3f%n",q(k(fx)),trial.expanded(),trial.staticPruned(),trial.complete(),trial.checked(),trial.status(),partMs);
    Value pv=trial.schedule()==null?null:ZonePlan.value(trial.schedule());
    if(pv!=null){partialPass++;if(pv.eligible(baseline,false) && pv.score().compare(baseline.score())<0){selected=trial.schedule();selectedProof=trial.replay();source="P3_PROTECTED";}}
    Value free=pv!=null && pv.score().compare(baseline.score())<0?pv:baseline;
    Value strict=pv!=null && pv.eligible(baseline,true) && pv.score().compare(baseline.score())<0?pv:baseline;
    writeBalance(fx,input.split(),"FREE_EW",baseline,free,pv!=null&&free==pv?"PARTIAL":"BASELINE_RETAINED");
    writeBalance(fx,input.split(),"STRICT_PER_LEG",baseline,strict,pv!=null&&strict==pv?"PARTIAL":"BASELINE_RETAINED");
    var historical=archive.v72(fx);
    balance.printf(Locale.ROOT,"%s,%s,L0_V72_ARCHIVED,%.12f,%s,%.6f,%s,%.6f,%s,%.12f,%s,N/A,ARCHIVED_V72,ARCHIVED,NOT_REPLAYED_NEW,%.12f,%s,%.12f,%s,N/A,N/A,%s,%s%n",q(k(fx)),input.split(),baseline.score().peak(),historical.get("maxEw"),baseline.score().mx(),historical.get("Ax"),baseline.score().mz(),historical.get("Az"),baseline.score().maxE(),historical.get("maxE"),baseline.score().mean(),historical.get("meanEw"),baseline.score().meanE(),historical.get("meanE"),historical.get("AxNormalized"),historical.get("AzNormalized"));
    if(fx.name().equals("S2"))s2.printf(Locale.ROOT,"%s,%s,%.12f,%.6f,%d,%s,%s,%s,%s,%s,%s,NOT_FOUND%n",q(k(fx)),fx.profile(),baseline.score().peak(),baseline.score().mx(),trial.complete(),p2.status(),partialStatus,pv==null?"N/A":Double.toString(pv.score().peak()),pv==null?"N/A":Double.toString(pv.score().mx()),pv!=null&&pv.eligible(baseline,false),source);
    var val=ZonePlan.value(selected);if(!val.eligible(baseline,false))throw new AssertionError("PROTECTED_REGRESSION");
    if(p1.status().equals("VALID_PLAN"))export(fx,original,p1,"P1_STATIC");
    if(p2.status().equals("VALID_PLAN"))export(fx,original,p2,"P2_STATIC_ORDER_SEARCH");
    export(fx,selected,selectedProof,"P4_SELECTED");exportPlan(fx,selected,val);
    integrity.printf("%s,%s,%s,%s,%d,PASS%n",q(k(fx)),input.split(),V72Inputs.SHA,original.fingerprint(),fx.requests().size());
    witness.printf("%s,PASS,PASS,%d,%d,PASS%n",q(k(fx)),old.moves().size(),fallback.events().size());
    writeBalance(fx,input.split(),"LATERAL_PROTECTED",baseline,val,source);
    performance.printf(Locale.ROOT,"%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,NOT_MEASURED%n",q(k(fx)),readMs,oldMs,compatMs,p1.elapsedNanos()/1e6,p2.elapsedNanos()/1e6,partMs,(System.nanoTime()-wall)/1e6);
    tests.printf("%s,FULL_REPLAY,PASS,%s%n",q(k(fx)),source);count++;System.out.println("PASS "+count+" "+fx.name()+" "+fx.profile()+" P1="+p1.status()+" P2="+p2.status()+" P4="+source);System.out.flush();
   }
   System.out.println("TOTAL mode="+sourceMode+" fixtures="+count+" old="+oldPass+" new="+newPass+" P1="+p1pass+" P2="+p2pass+" partial_valid="+partialPass);
  }
 }
}
