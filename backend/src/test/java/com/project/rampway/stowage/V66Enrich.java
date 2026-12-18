package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 생성된 구간 행을 차량별 좌표에서 재계산하고 모멘트 최악 구간을 덧붙인다. */
public final class V66Enrich {
 record Key(String scenario,String profile,String cap,String layout,String wall,String phase,String strategy,String objective) {}
 static Key key(Map<String,String> r){return new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("layout_id"),r.get("wall_gap_mm"),r.get("phase"),r.get("strategy"),r.get("balance_objective"));}
 static double num(Map<String,String> r,String field){return Double.parseDouble(r.get(field));}
 static List<Map<String,String>> read(Path p)throws Exception{var l=Files.readAllLines(p);var h=V65Replay.parse(l.getFirst());return l.stream().skip(1).map(s->V65Replay.row(h,s)).toList();}
 public static void main(String[] args)throws Exception {
  var dir=Path.of(args[0]);double width=Double.parseDouble(args[1]),length=Double.parseDouble(args[2]),target=Double.parseDouble(args[3]),ref=Double.parseDouble(args[4]);
  var summaries=Files.readAllLines(dir.resolve("test-results.csv"));var h=V65Replay.parse(summaries.getFirst());
  if(h.contains("seed"))throw new IllegalStateException("Already enriched");
  var leg=read(dir.resolve("leg-results.csv"));var ps=read(dir.resolve("placement-results.csv"));
  var legs=leg.stream().collect(Collectors.groupingBy(V66Enrich::key));var cars=ps.stream().collect(Collectors.groupingBy(V66Enrich::key));
  var seen=new HashSet<Key>();var result=new ArrayList<String>();result.add(summaries.getFirst()+",max_abs_mx_stop_order,max_abs_mz_stop_order,seed");int verified=0,missing=0;
  for(int i=1;i<summaries.size();i++) {
   var row=V65Replay.row(h,summaries.get(i));var k=key(row);if(!seen.add(k))throw new AssertionError("duplicate result "+k);
   if(!row.get("validation").equals("PASS")){if(legs.containsKey(k)||cars.containsKey(k))throw new AssertionError("failed row has output");result.add(summaries.get(i)+",N/A,N/A,N/A");missing++;continue;}
   var segments=legs.get(k);var vehicles=cars.get(k);if(segments==null||vehicles==null)throw new AssertionError("missing linked rows "+k);
   var stops=new HashSet<Integer>();double maxE=0,sumE=0,maxEw=0,sumEw=0,maxMx=-1,maxMz=-1;int worstMx=-1,worstMz=-1;
   for(var segment:segments){int stop=Integer.parseInt(segment.get("stop_order"));if(!stops.add(stop))throw new AssertionError("duplicate stop");
    var active=vehicles.stream().filter(v->Integer.parseInt(v.get("board"))<=stop&&Integer.parseInt(v.get("exit"))>stop).toList();
    String ids=active.stream().map(v->Long.parseLong(v.get("vehicle_id"))).sorted().map(String::valueOf).collect(Collectors.joining(", ","[","]"));
    double w=0,mx=0,mz=0;for(var v:active){double kg=num(v,"kg");w+=kg;mx+=kg*num(v,"x_mm")/1000;mz+=kg*(num(v,"z_mm")-target)/1000;}
    double e=w==0?0:Math.hypot(mx/(w*width/2000.0),mz/(w*length/2000.0));
    double ew=Math.hypot(mx/(ref*width/2000.0),mz/(ref*length/2000.0));
    if(!ids.equals(segment.get("active_ids"))||Math.abs(w-num(segment,"W_kg"))>1e-6||Math.abs(mx-num(segment,"Mx_kgm"))>.0011||Math.abs(mz-num(segment,"Mz_kgm"))>.0011||Math.abs(e-num(segment,"E"))>1e-9||Math.abs(ew-num(segment,"Ew"))>1e-9)throw new AssertionError("segment mismatch "+k+" stop="+stop);
    maxE=Math.max(maxE,e);sumE+=e;maxEw=Math.max(maxEw,ew);sumEw+=ew;
    if(Math.abs(mx)>maxMx+1e-9||(Math.abs(Math.abs(mx)-maxMx)<=1e-9&&(worstMx<0||stop<worstMx))){maxMx=Math.abs(mx);worstMx=stop;}
    if(Math.abs(mz)>maxMz+1e-9||(Math.abs(Math.abs(mz)-maxMz)<=1e-9&&(worstMz<0||stop<worstMz))){maxMz=Math.abs(mz);worstMz=stop;}
   }
   if(Math.abs(maxE-num(row,"voyage_max"))>1e-8||Math.abs(sumE/segments.size()-num(row,"voyage_mean"))>1e-8||Math.abs(maxEw-num(row,"voyage_weighted_max"))>1e-8||Math.abs(sumEw/segments.size()-num(row,"voyage_weighted_mean"))>1e-8||Math.abs(maxMx-num(row,"max_abs_mx_kgm"))>.0011||Math.abs(maxMz-num(row,"max_abs_mz_kgm"))>.0011)throw new AssertionError("summary mismatch "+k);
   result.add(summaries.get(i)+","+worstMx+","+worstMz+",N/A");verified++;
  }
  Files.write(dir.resolve("test-results.csv"),result);
  for(String name:List.of("leg-results.csv","placement-results.csv","lane-results.csv")) {
   Path file=dir.resolve(name);var lines=Files.readAllLines(file);boolean addPolicy=!V65Replay.parse(lines.getFirst()).contains("clearance_policy_id");
   var amended=new ArrayList<String>();
   amended.add(lines.getFirst()+(addPolicy?",clearance_policy_id":"")+",seed");
   for(int i=1;i<lines.size();i++)amended.add(lines.get(i)+(addPolicy?",DIR_600_600_1000":"")+",N/A");
   Files.write(file,amended);
  }
  System.out.println("PASS coordinate/leg/summary checks="+verified+" no_result="+missing+" leg_rows="+leg.size());
 }
}
