package com.project.rampway.stowage;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 동일 fixture의 V6.5/V6.6 재실행과 V6.7 단계 결과를 결합한다. */
public final class V67RegressionReport {
 static List<Map<String,String>> read(Path p)throws Exception{var lines=Files.readAllLines(p);var h=V65Replay.parse(lines.getFirst());return lines.stream().skip(1).map(x->V65Replay.row(h,x)).toList();}
 static String q(Object s){return "\""+String.valueOf(s).replace("\"","\"\"")+"\"";}
 static String shortName(String name){return name.startsWith("CAP_")?name.substring(0,name.lastIndexOf('_')):name;}
 public static void main(String[] args)throws Exception{
  Path out=Path.of(args[0]);var baseline=read(out.resolve("baseline-diagnosis.csv"));var stages=read(out.resolve("search-budget-results.csv"));var archive=new V67Archive(Path.of(args[1]));
  var replay=read(Path.of(args[2]));int count=0;
  try(var w=new PrintWriter(Files.newBufferedWriter(out.resolve("regression-comparison.csv")))){
   w.println("scenario,profile,layout_id,wall_gap_mm,cap_ratio,strategy,objective,mode,budget,v65_placed,v65_ids,v65_E,v65_Ew,v65_max_abs_Mx,v65_max_abs_Mz,v65_engine_calls,v65_time_ms,v66_placed,v66_ids,v66_E,v66_Ew,v66_max_abs_Mx,v66_max_abs_Mz,v66_engine_calls,v66_time_ms,v67_placed,v67_ids,v67_E,v67_Ew,v67_max_abs_Mx,v67_max_abs_Mz,v67_engine_calls,v67_setup_ms,v67_search_ms,v67_vs_v66_count,v67_vs_v65_count,v66_seed_ids_same,v65_replay_status,v67_status,validation");
   for(var s:stages){if(!s.get("phase").equals("ADMISSION"))continue;String scenario=s.get("scenario"),profile=s.get("profile"),layout=s.get("layout_id");
    var old=baseline.stream().filter(x->x.get("scenario").equals(shortName(scenario))&&x.get("profile").equals(profile)&&x.get("layout").equals(layout)&&x.get("engine").equals("V66")).findFirst().orElseThrow();
    var key=new V67Archive.Key(scenario,profile,"1.00",layout,"300","ADMISSION","AUTO","CENTER_OFFSET");var archived=archive.rows().get(key);
    var legacy=baseline.stream().filter(x->x.get("scenario").equals(shortName(scenario))&&x.get("profile").equals(profile)&&x.get("layout").equals("OPEN")&&x.get("engine").equals("V65")).findFirst().orElseThrow();
    String v65Count="N/A",v65Ids="",v65E="N/A",v65Ew="N/A",v65Mx="N/A",v65Mz="N/A",calls="N/A",ms="N/A",difference="N/A",replayStatus="NOT_COMPARABLE_LAYOUT";
    if(layout.equals("OPEN")){
     v65Count=legacy.get("placed");v65Ids=legacy.get("ids");v65E=legacy.get("score_E");v65Ew=legacy.get("score_Ew");v65Mx=legacy.get("max_abs_mx_kgm");v65Mz=legacy.get("max_abs_mz_kgm");calls=legacy.get("actual_engine_calls");ms=legacy.get("time_ms");difference=Integer.toString(Integer.parseInt(s.get("placed_count"))-Integer.parseInt(v65Count));
     var match=replay.stream().filter(x->x.get("scenario").equals(scenario)&&x.get("profile").equals(profile)&&x.get("cap_ratio").equals("1.00")&&x.get("requested_strategy").equals("AUTO")).findFirst();
     replayStatus=match.isPresent()&&match.get().get("placed_ids").equals(v65Ids)&&Math.abs(Double.parseDouble(match.get().get("voyage_weighted_max"))-Double.parseDouble(v65Ew))<1e-8?"IDS_AND_EW_MATCH_CSV":"DIFFERENT_OR_MISSING_REPLAY";
    }
    int diff=Integer.parseInt(s.get("placed_count"))-Integer.parseInt(old.get("placed"));
    var fields=List.of(scenario,profile,layout,"300","1.00","AUTO","CENTER_OFFSET",s.get("mode"),s.get("target_budget"),v65Count,v65Ids,v65E,v65Ew,v65Mx,v65Mz,calls,ms,old.get("placed"),old.get("ids"),old.get("score_E"),old.get("score_Ew"),old.get("max_abs_mx_kgm"),old.get("max_abs_mz_kgm"),old.get("actual_engine_calls"),old.get("time_ms"),s.get("placed_count"),s.get("placed_ids"),s.get("voyage_max"),s.get("voyage_weighted_max"),s.get("max_abs_mx_kgm"),s.get("max_abs_mz_kgm"),s.get("cumulative_engine_calls"),s.get("setup_ms"),s.get("cumulative_search_ms"),Integer.toString(diff),difference,Boolean.toString(old.get("ids").equals(archived.get("placed_ids"))),replayStatus,s.get("termination"),s.get("validation"));
    w.println(fields.stream().map(V67RegressionReport::q).collect(Collectors.joining(",")));count++;
   }
  }
  System.out.println("PASS regression comparison rows="+count);
 }
}
