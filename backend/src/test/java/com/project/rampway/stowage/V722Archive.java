package com.project.rampway.stowage;
import java.nio.file.*;
import java.io.*;
import java.util.*;
import static com.project.rampway.stowage.ZonePlan.*;

/** Restores archived selected poses and separately regenerates the original V7.2.1 witness. */
public final class V722Archive {
 private static String key(Map<String,String> r){return r.get("fingerprint")+"/"+r.get("visit");}
 private boolean selected(Map<String,String> r){return r.get("mode").equals(mode)&&r.get("strategy").equals("ZONE_ADAPTIVE_LATERAL_PROTECTED")&&r.get("K").equals("8")&&r.get("budget").equals("2500")&&r.get("phase").equals("SELECTED_SIM");}
 private Map<String,List<Map<String,String>>> read(Path path)throws Exception {
  var map=new HashMap<String,List<Map<String,String>>>();
  try(var reader=Files.newBufferedReader(path)){var head=V65Replay.parse(reader.readLine());String line;
   while((line=reader.readLine())!=null){var r=V65Replay.row(head,line);if(selected(r))map.computeIfAbsent(key(r),x->new ArrayList<>()).add(r);}}
  return map;
 }
 private final Map<String,List<Map<String,String>>> lanes,cars;private final Map<String,Map<String,String>> summary=new HashMap<>(),v72=new HashMap<>();private final String mode;
 public V722Archive(Path folder)throws Exception {this(folder,"BLIND");}
 public V722Archive(Path folder,String mode)throws Exception {
  if(!mode.equals("BLIND")&&!mode.equals("WARM"))throw new IllegalArgumentException("UNKNOWN_MODE");this.mode=mode;
  lanes=read(folder.resolve("zone-layout-results.csv"));cars=read(folder.resolve("placement-results.csv"));
  try(var reader=Files.newBufferedReader(folder.resolve("balance-comparison.csv"))){var head=V65Replay.parse(reader.readLine());String line;
   while((line=reader.readLine())!=null){var r=V65Replay.row(head,line);
    if(r.get("mode").equals(mode)&&r.get("strategy").equals("V72_K8")&&r.get("K").equals("8")&&r.get("budget").equals("2500"))v72.put(r.get("fingerprint"),r);
    if(r.get("mode").equals(mode)&&r.get("strategy").equals("ZONE_ADAPTIVE_LATERAL_PROTECTED")&&r.get("K").equals("8")&&r.get("budget").equals("2500")&&r.get("selected").equals("true")){
    if(summary.put(r.get("fingerprint"),r)!=null)throw new IllegalArgumentException("DUPLICATE_ARCHIVE");}}
  }
  if(summary.size()!=62 || v72.size()!=62)throw new IllegalArgumentException("MISSING_ARCHIVE_62 "+summary.size());
 }
 public Map<String,String> v72(ReservationWitness.Fixture f){return Map.copyOf(v72.get(f.fingerprint()));}
 public Schedule load(ReservationWitness.Fixture f){
  var manifest=new HashMap<Long,StowageEngine.Vehicle>();for(var v:f.requests())manifest.put(v.id(),v);var frames=new ArrayList<Frame>();
  for(var visit:f.visits()){
   String k=f.fingerprint()+"/"+visit.order();var segments=lanes.get(k);if(segments==null)throw new IllegalArgumentException("MISSING_LAYOUT "+k);
   var bow=new ArrayList<Segment>();var stern=new ArrayList<Segment>();
   for(var x:segments){var l=new Segment(x.get("segment"),x.get("zone"),Double.parseDouble(x.get("center")),Integer.parseInt(x.get("width")),Double.parseDouble(x.get("start")),Double.parseDouble(x.get("end")));if(l.zone().equals("S"))stern.add(l);else bow.add(l);}
   bow.sort(Comparator.comparingDouble(Segment::x));stern.sort(Comparator.comparingDouble(Segment::x));var grid=new Grid(bow.getFirst().end(),bow,stern);var placed=new ArrayList<Car>();
   for(var x:cars.getOrDefault(k,List.of())){
    long id=Long.parseLong(x.get("id"));var v=manifest.get(id);if(v==null||!v.type().name().equals(x.get("type"))||v.width()!=Integer.parseInt(x.get("width"))||v.length()!=Integer.parseInt(x.get("length"))||v.height()!=Integer.parseInt(x.get("height"))||v.kg()!=Double.parseDouble(x.get("kg"))||v.board()!=Integer.parseInt(x.get("board"))||v.exit()!=Integer.parseInt(x.get("exit")))throw new IllegalArgumentException("FIXTURE_DATA_MISMATCH "+id);
    var c=ZonePlan.car(grid,v,Double.parseDouble(x.get("x")),Double.parseDouble(x.get("z")),Integer.parseInt(x.get("originalLane")));
    if(!c.occupied().toString().equals(x.get("segments")))throw new IllegalArgumentException("SEGMENT_SIGNATURE_MISMATCH "+id);placed.add(c);
   }
   frames.add(new Frame(grid,placed));
  }
  var p=new Schedule(frames);var row=summary.get(f.fingerprint());if(row==null||!row.get("proofHash").equals(p.fingerprint()))throw new IllegalArgumentException("PLAN_FINGERPRINT_MISMATCH "+f.name());return p;
 }
}
