package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 차량별 좌표에서 구간 및 요약 지표를 독립적으로 다시 계산한다. */
public final class V67Consistency {
 record Key(String scenario,String profile,String cap,String layout,String wall,String phase,String strategy,String objective){}
 static Key key(Map<String,String> r){return new Key(r.get("scenario"),r.get("profile"),r.get("cap_ratio"),r.get("layout_id"),r.get("wall_gap_mm"),r.get("phase"),r.get("strategy"),r.get("balance_objective"));}
 static List<Map<String,String>> read(Path p)throws Exception{var l=Files.readAllLines(p);var h=V65Replay.parse(l.getFirst());return l.stream().skip(1).map(x->V65Replay.row(h,x)).toList();}
 static double n(Map<String,String> r,String k){return Double.parseDouble(r.get(k));}
 public static void main(String[] args)throws Exception{
  Path dir=Path.of(args[0]);var summaries=read(dir.resolve("test-results.csv"));var segmentRows=read(dir.resolve("leg-results.csv"));var positionRows=read(dir.resolve("placement-results.csv"));
  var legs=segmentRows.stream().collect(Collectors.groupingBy(V67Consistency::key));var cars=positionRows.stream().collect(Collectors.groupingBy(V67Consistency::key));var seen=new HashSet<Key>();int verified=0;
  for(var s:summaries){var k=key(s);if(!seen.add(k))throw new AssertionError("duplicate summary");if(!s.get("validation").equals("PASS"))continue;
   var ls=legs.get(k);var vs=cars.get(k);if(ls==null||vs==null)throw new AssertionError("missing linked rows");var stops=new HashSet<Integer>();double max=0,sum=0,maxW=0,sumW=0;
   for(var l:ls){int stop=Integer.parseInt(l.get("stop_order"));if(!stops.add(stop))throw new AssertionError("duplicate segment");
    var active=vs.stream().filter(v->Integer.parseInt(v.get("board"))<=stop&&Integer.parseInt(v.get("exit"))>stop).toList();
    String ids=active.stream().map(v->Long.parseLong(v.get("vehicle_id"))).sorted().collect(Collectors.toCollection(TreeSet::new)).toString();
    double w=0,mx=0,mz=0;for(var v:active){double mass=n(v,"kg");w+=mass;mx+=mass*n(v,"x_mm")/1000;mz+=mass*(n(v,"z_mm")-22335)/1000;}
    double e=w==0?0:Math.hypot(mx/(w*6.0875),mz/(w*16.335));double ew=Math.hypot(mx/(175277*6.0875),mz/(175277*16.335));
    if(!ids.equals(l.get("active_ids"))||Math.abs(w-n(l,"W_kg"))>1e-6||Math.abs(mx-n(l,"Mx_kgm"))>.0011||Math.abs(mz-n(l,"Mz_kgm"))>.0011||Math.abs(e-n(l,"E"))>1e-9||Math.abs(ew-n(l,"Ew"))>1e-9)throw new AssertionError("segment mismatch "+k);
    max=Math.max(max,e);sum+=e;maxW=Math.max(maxW,ew);sumW+=ew;
   }
   if(Math.abs(max-n(s,"voyage_max"))>1e-8||Math.abs(sum/ls.size()-n(s,"voyage_mean"))>1e-8||Math.abs(maxW-n(s,"voyage_weighted_max"))>1e-8||Math.abs(sumW/ls.size()-n(s,"voyage_weighted_mean"))>1e-8)throw new AssertionError("summary mismatch "+k);verified++;
  }
  System.out.println("PASS coordinate/segment/summary="+verified+" segments="+segmentRows.size());
 }
}
