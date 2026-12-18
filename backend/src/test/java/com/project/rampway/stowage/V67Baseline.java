package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 코드 변경 전 동일 입력에 대한 V6.5/V6.6 진단. */
public final class V67Baseline {
 static List<StowageEngine.Vehicle> input(String name,int profile){
  if(name.startsWith("CAP_")){int[] c=new int[15];int type=name.contains("SMALL")?0:name.contains("MEDIUM")?1:2;c[type]=type==0?36:type==1?31:21;return V63Tests.repeat(c,profile,true);}
  int[][] ds={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1}};return V63Tests.repeat(ds[Integer.parseInt(name.substring(7))],profile,false);
 }
 public static void main(String[] args)throws Exception{
  var rows=new ArrayList<String>();rows.add("scenario,profile,layout,engine,input,placed,ids,lane_pattern,score_E,score_Ew,max_abs_mx_kgm,max_abs_mz_kgm,actual_engine_calls,patterns,time_ms,status");
  for(int profile=0;profile<2;profile++)for(String name:List.of("CAP_SMALL","CAP_MEDIUM","CAP_LARGE","DEMAND_0","DEMAND_1","DEMAND_2")){
   var input=input(name,profile);var d=V66Fixtures.deck(300,1);long t=System.nanoTime();var legacy=new AdaptiveStowagePlanner().initial(d,0,input,PlacementStrategy.AUTO,false,null);long ms=(System.nanoTime()-t)/1000000;
   int patterns=legacy.candidates().stream().mapToInt(AdaptiveStowagePlanner.Candidate::evaluatedPatterns).sum();
   int calls=legacy.candidates().stream().mapToInt(c->c.evaluatedPatterns()*(c.strategy()==PlacementStrategy.CAPACITY_FIRST?3:c.strategy()==PlacementStrategy.BALANCE_FIRST?6:9)).sum();
   var lp=legacy.plan();new PlacementValidator().validate(lp,0,List.of(),input);var lm=MassWeightedBalanceEvaluator.evaluate(lp,V63Tests.BUDGET,0);String ids=lp.result().placements().stream().map(p->p.vehicle().id()).sorted().map(String::valueOf).collect(java.util.stream.Collectors.joining("|"));
   rows.add(String.format(Locale.ROOT,"%s,%s,OPEN,V65,%d,%d,\"%s\",\"%s\",%.9f,%.9f,%.3f,%.3f,%d,%d,%d,PASS",name,V63Tests.profile(profile),input.size(),lp.result().placements().size(),ids,lp.deck().widths(),lm.centerMax(),lm.weightedMax(),lm.maxAbsMx(),lm.maxAbsMz(),calls,patterns,ms));
   for(int len:new int[]{0,5000}){t=System.nanoTime();var o=new CasingPlanner(LoadingGroupPolicy.DEFAULT,450,V63Tests.BUDGET).initial(d,0,input,V66Fixtures.obstacles(d,len),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null);ms=(System.nanoTime()-t)/1000000;
    var p=o.result().plan();new PlacementValidator().validate(p,0,List.of(),input,o.result().geometry());var cm=MassWeightedBalanceEvaluator.evaluate(p,V63Tests.BUDGET,0);ids=p.result().placements().stream().map(x->x.vehicle().id()).sorted().map(String::valueOf).collect(java.util.stream.Collectors.joining("|"));
    rows.add(String.format(Locale.ROOT,"%s,%s,%s,V66,%d,%d,\"%s\",\"%s\",%.9f,%.9f,%.3f,%.3f,%d,N/A,%d,%s",name,V63Tests.profile(profile),len==0?"OPEN":"CASING_L5000",input.size(),p.result().placements().size(),ids,p.deck().widths(),cm.centerMax(),cm.weightedMax(),cm.maxAbsMx(),cm.maxAbsMz(),o.exploredCandidates(),ms,o.status()));}
   System.out.println("PASS baseline "+name+" "+V63Tests.profile(profile));System.out.flush();
  }
  Files.write(Path.of(args[0]),rows);System.out.println("PASS baseline rows="+rows.size());
 }
}
