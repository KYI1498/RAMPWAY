package com.project.rampway.stowage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import java.util.regex.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;
/** Round-trips exported CSV evidence and verifies it without invoking any path planner. */
public final class V722EvidenceAudit {
 static Map<String,List<Map<String,String>>> read(Path file)throws Exception {
  var result=new LinkedHashMap<String,List<Map<String,String>>>();try(var reader=Files.newBufferedReader(file)){var header=V65Replay.parse(reader.readLine());String line;while((line=reader.readLine())!=null){var r=V65Replay.row(header,line);result.computeIfAbsent(r.get("fixture_key"),x->new ArrayList<>()).add(r);}}return result;
 }
 static String key(Fixture f){return f.name()+"/"+f.profile()+"/"+f.fingerprint();}
 static List<Point> points(String value){var out=new ArrayList<Point>();var matcher=Pattern.compile("Point\\[x=([^,]+), z=([^\\]]+)\\]").matcher(value);while(matcher.find())out.add(new Point(Double.parseDouble(matcher.group(1)),Double.parseDouble(matcher.group(2))));check(out.size()>=2,"PATH_PARSE");return out;}
 public static void main(String[] args)throws Exception{
  Path fixture=Path.of(args[0]),out=Path.of(args[1]);var positions=read(out.resolve("placement-results.csv"));var zones=read(out.resolve("zone-layout-results.csv"));var paths=read(out.resolve("free-space-path-results.csv"));var events=read(out.resolve("movement-events.csv"));var segments=read(out.resolve("path-segment-validation.csv"));var legRows=read(out.resolve("leg-results.csv"));var fixedRows=read(out.resolve("fixed-placement-validation.csv"));int fixtures=0,proofs=0;
  try(var report=new PrintWriter(Files.newBufferedWriter(out.resolve("independent-evidence-replay.csv")))){
   report.println("fixture_key,fixture_hash,schedule_hash,events,selected_plan_reconstructed,new_verifier,ledger_replay,status");
   for(var input:V72Inputs.read(fixture)){
    var f=input.f();String key=key(f);var manifest=new HashMap<Long,StowageEngine.Vehicle>();for(var v:f.requests())manifest.put(v.id(),v);var frames=new ArrayList<Frame>();var byId=new HashMap<Long,Car>();
    for(var visit:f.visits()){
     var bow=new ArrayList<Segment>();var stern=new ArrayList<Segment>();
     for(var r:zones.getOrDefault(key,List.of()))if(Integer.parseInt(r.get("visit"))==visit.order()){
      var l=new Segment(r.get("segment"),r.get("zone"),Double.parseDouble(r.get("center_mm")),Integer.parseInt(r.get("width_mm")),Double.parseDouble(r.get("start_mm")),Double.parseDouble(r.get("end_mm")));
      if(l.zone().equals("S"))stern.add(l);else bow.add(l);
     }
     bow.sort(Comparator.comparingDouble(Segment::x));stern.sort(Comparator.comparingDouble(Segment::x));check(!bow.isEmpty(),"NO_GRID");var grid=new Grid(bow.getFirst().end(),bow,stern);var ps=new ArrayList<Car>();
     for(var r:positions.getOrDefault(key,List.of()))if(Integer.parseInt(r.get("visit"))==visit.order()){
      long id=Long.parseLong(r.get("id"));var v=manifest.get(id);check(v!=null && v.type().name().equals(r.get("type")) && v.width()==Integer.parseInt(r.get("width_mm"))&&v.length()==Integer.parseInt(r.get("length_mm"))&&v.height()==Integer.parseInt(r.get("height_mm"))&&v.kg()==Double.parseDouble(r.get("kg"))&&v.board()==Integer.parseInt(r.get("board"))&&v.exit()==Integer.parseInt(r.get("exit")),"CAR_DATA");
      check(r.get("y_mm").equals("0")&&r.get("yaw_deg").equals("0"),"POSE_ROTATION");
      var car=ZonePlan.car(grid,v,Double.parseDouble(r.get("x_mm")),Double.parseDouble(r.get("z_mm")),Integer.parseInt(r.get("original_lane")));
      check(car.signature().equals(r.get("signature")),"EXPORTED_SIGNATURE");var previous=byId.putIfAbsent(id,car);check(previous==null||previous.equals(car),"FIXED_MOVED");ps.add(car);
     }
     frames.add(new Frame(grid,ps));
    }
    var schedule=new Schedule(frames);
    var exportedLegs=legRows.getOrDefault(key,List.of());check(exportedLegs.size()==frames.size(),"LEG_COUNT");
    for(int i=0;i<frames.size();i++){
     var r=exportedLegs.get(i);check(Integer.parseInt(r.get("visit"))==i,"LEG_ORDER");double w=0,mx=0,mz=0;
     for(var car:frames.get(i).cars()){w+=car.v().kg();mx+=car.v().kg()*car.x()/1000;mz+=car.v().kg()*(car.z()-28100)/1000;}
     double ew=Math.hypot(mx/6.4,mz/22.1)/175277,e=w==0?0:ew*175277/w;
     check(Math.abs(w-Double.parseDouble(r.get("W_kg")))<.0011 && Math.abs(mx-Double.parseDouble(r.get("Mx_kgm")))<.0011 && Math.abs(mz-Double.parseDouble(r.get("Mz_kgm")))<.0011 && Math.abs(e-Double.parseDouble(r.get("E")))<1e-9 && Math.abs(ew-Double.parseDouble(r.get("Ew")))<1e-9 && r.get("active_ids").equals(frames.get(i).ids().toString()),"LEG_METRICS");
    }
    for(var r:fixedRows.getOrDefault(key,List.of()))check(r.get("validation").equals("PASS")&&r.get("before_signature").equals(r.get("after_signature")),"FIXED_EXPORT");
    var all=new ArrayList<FreeSpaceAccess.Proof>();
    for(var r:paths.getOrDefault(key,List.of())){
     if(!r.get("mode").equals("P4_SELECTED"))continue;
     check(r.get("schedule_fingerprint").equals(schedule.fingerprint()),"SCHEDULE_FINGERPRINT");int seq=Integer.parseInt(r.get("event"));check(seq==all.size(),"EVENT_SEQUENCE");long id=Long.parseLong(r.get("id"));var c=byId.get(id);check(c!=null,"UNKNOWN_EVENT_ID");
     var gate=FreeSpaceAccess.Gate.defaultGate();check(gate.toString().equals(r.get("gate")),"GATE");
     all.add(new FreeSpaceAccess.Proof(Integer.parseInt(r.get("visit")),seq,r.get("action").equals("LOAD"),c,gate,r.get("policy"),r.get("snapshot_hash"),points(r.get("waypoints")),r.get("proof_hash")));
    }
    var proof=new FreeSpaceVoyage.Replay(f.fingerprint(),schedule.fingerprint(),all,"VALID_PLAN",0,0,0);FreeSpaceVoyage.verifyReplay(f,schedule,proof);
    var execution=new FreeSpaceVoyage.Execution(f,schedule,proof);var exported=events.getOrDefault(key,List.of()).stream().filter(r->r.get("mode").equals("P4_SELECTED")).toList();check(exported.size()==all.size(),"LEDGER_LENGTH");
    for(int i=0;i<all.size();i++){
     var e=all.get(i);var r=exported.get(i);check(Integer.parseInt(r.get("event"))==i && Integer.parseInt(r.get("visit"))==e.stop() && Long.parseLong(r.get("id"))==e.vehicle().v().id() && r.get("action").equals(e.entering()?"LOAD":"UNLOAD"),"LEDGER_EVENT");
     check(r.get("occupied_before").equals(new TreeSet<>(execution.actual().keySet()).toString()),"LEDGER_BEFORE");
     var verification=FreeSpaceVerifier.verify(e,e.stop(),i,e.entering(),e.vehicle(),e.gate(),execution.actual().values());
     final int eventIndex=i;var segRows=segments.getOrDefault(key,List.of()).stream().filter(t->t.get("mode").equals("P4_SELECTED")&&Integer.parseInt(t.get("event"))==eventIndex).toList();
     check(segRows.size()==e.waypoints().size()-1,"SEGMENT_COUNT");
     for(int j=0;j<segRows.size();j++){
      var z=segRows.get(j);var a=e.waypoints().get(j);var b=e.waypoints().get(j+1);int normalized=e.entering()?j:verification.segments().size()-1-j;var expected=verification.segments().get(normalized);
      check(Integer.parseInt(z.get("segment"))==j && z.get("proof_hash").equals(e.digest()) && Double.parseDouble(z.get("x0"))==a.x() && Double.parseDouble(z.get("z0"))==a.z() && Double.parseDouble(z.get("x1"))==b.x() && Double.parseDouble(z.get("z1"))==b.z(),"SEGMENT_POINTS");
      check(Math.abs(Double.parseDouble(z.get("side_wall_gap_mm"))-expected.sideWallGap())<.00001 && Math.abs(Double.parseDouble(z.get("stern_wall_gap_mm"))-expected.sternWallGap())<.00001 && Math.abs(Double.parseDouble(z.get("casing_keepout_gap_mm"))-expected.casingKeepoutGap())<.00001 && Math.abs(Double.parseDouble(z.get("max_footprint_z_mm"))-expected.maxFootprintZ())<.00001 && Integer.parseInt(z.get("allowed_height_mm"))==expected.allowedHeight(),"SEGMENT_CLEARANCE");
      check(Double.isInfinite(expected.minVehicleGap())?z.get("min_vehicle_gap_mm").equals("N/A"):Math.abs(Double.parseDouble(z.get("min_vehicle_gap_mm"))-expected.minVehicleGap())<.00001,"SEGMENT_VEHICLE_GAP");
     }
     execution.confirm(e);check(r.get("occupied_after").equals(new TreeSet<>(execution.actual().keySet()).toString()),"LEDGER_AFTER");proofs++;
    }
    check(execution.complete(),"LEDGER_TERMINAL");report.println(V65Replay.csv(key)+","+f.fingerprint()+","+schedule.fingerprint()+","+all.size()+",PASS,PASS,PASS,PASS");fixtures++;
   }
  }
  System.out.println("PASS independent serialized evidence fixtures="+fixtures+" events="+proofs);
 }
}
