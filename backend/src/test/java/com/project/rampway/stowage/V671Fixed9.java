package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 기존 확정 차량 집합을 그대로 유지하며 600mm 및 각 케이싱에서 탐색한다. */
public final class V671Fixed9 {
 public static void main(String[] args)throws Exception{
  var rows=new ArrayList<String>();rows.add("profile,cap_ratio,layout_id,objective,input_count,placed_count,vehicle_ids,budget,actual_calls,termination,validation,E,Ew");int found=0,missing=0;
  for(int profile=0;profile<2;profile++)for(int length:new int[]{0,5000,7000})for(var objective:BalanceObjective.values()){
   var input=V63Tests.fixed9(profile);var d=V671Layout.deck(V63Tests.BUDGET*.8,List.of(1835,1835,1835));var s=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET).begin(d,0,input,V671Layout.casing(d,length),PlacementStrategy.AUTO,objective,true,null);var stage=s.advance(10000);var lp=stage.best();
   if(lp==null){missing++;rows.add(V63Tests.profile(profile)+",0.80,"+V671Experiment.layout(length)+","+objective+",9,0,\"\",10000,"+stage.evaluated()+","+stage.status()+",NOT_VALIDATED,N/A,N/A");continue;}
   new PlacementValidator().validate(lp.plan(),0,List.of(),input,lp.geometry());if(lp.plan().result().placements().size()!=9||!lp.plan().result().rejected().isEmpty())throw new AssertionError("fixed set changed");
   var m=MassWeightedBalanceEvaluator.evaluate(lp.plan(),V63Tests.BUDGET,0);rows.add(String.format(Locale.ROOT,"%s,0.80,%s,%s,9,9,\"%s\",10000,%d,%s,PASS,%.12f,%.12f",V63Tests.profile(profile),V671Experiment.layout(length),objective,V671Experiment.ids(lp),stage.evaluated(),stage.status(),m.centerMax(),m.weightedMax()));found++;
  }
  Files.write(Path.of(args[0]),rows);System.out.println("PASS fixed9 validated="+found+" not_found="+missing);
 }
}
