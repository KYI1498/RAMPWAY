package com.project.rampway.stowage;

import java.nio.file.*;
import java.io.PrintWriter;
import java.util.*;
import java.util.stream.Collectors;

/** 수용 후 집합을 고정하고 별도 Z 위치 탐색을 검증한다. */
public final class V67Refinement {
 static String ids(CasingPlanner.LayoutPlan p){return p.plan().result().placements().stream().map(x->x.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
 public static void main(String[] args)throws Exception {
  var rows=new ArrayList<String>();rows.add("scenario,profile,layout_id,strategy,objective,accepted_count,accepted_ids,admission_engine_calls,refinement_proposal_limit,refinement_proposals,valid_proposals,invalid_proposals,refinement_limit_reached,before_E,after_E,before_Ew,after_Ew,before_max_Mx,after_max_Mx,before_max_Mz,after_max_Mz,elapsed_ms,same_vehicle_set,validation,path_validation");
  int cases=0,checks=0;
  Path output=Path.of(args[0]); Path dir=output.getParent();
  try(var positions=new PrintWriter(Files.newBufferedWriter(dir.resolve("refinement-placement-results.csv")));
      var legs=new PrintWriter(Files.newBufferedWriter(dir.resolve("refinement-leg-results.csv")));
      var lanes=new PrintWriter(Files.newBufferedWriter(dir.resolve("refinement-lane-results.csv")));
      var clearance=new PrintWriter(Files.newBufferedWriter(dir.resolve("refinement-clearance-validation.csv")))) {
   positions.println("scenario,profile,layout_id,objective,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,z_mm,loading_order");
   legs.println("scenario,profile,layout_id,objective,stop_order,W_kg,Gx_mm,Gz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ewx,Ewz,Ew");
   lanes.println("scenario,profile,layout_id,objective,lane,x_mm,width_mm,accessible_z_end_mm");
   clearance.println("case_key,vehicle_id,relation,actual_mm,required_mm,status,note");
  for(int profile=0;profile<2;profile++)for(String scenario:List.of("CAP_SMALL","CAP_MEDIUM","CAP_LARGE","DEMAND_0","DEMAND_1","DEMAND_2"))for(int length:new int[]{0,5000})for(var objective:BalanceObjective.values()){
   var input=V67Baseline.input(scenario,profile);var deck=V66Fixtures.deck(300,1);var obstacles=V66Fixtures.obstacles(deck,length);
   var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET);var admission=planner.begin(deck,0,input,obstacles,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null);
   var selected=admission.advance(450);if(selected.best()==null)throw new AssertionError("admission missing");
   var before=MassWeightedBalanceEvaluator.evaluate(selected.best().plan(),V63Tests.BUDGET,0);String expected=ids(selected.best());
   var locked=admission.lockSelected(objective);var result=locked.refineSelected(250,8,100000);
   var after=MassWeightedBalanceEvaluator.evaluate(result.best().plan(),V63Tests.BUDGET,0);
   if(!ids(result.best()).equals(expected))throw new AssertionError("fixed IDs changed");
   if(objective==BalanceObjective.CENTER_OFFSET&&after.centerMax()>before.centerMax()+1e-12)throw new AssertionError("center regression");
   if(objective==BalanceObjective.MASS_WEIGHTED_MOMENT&&after.weightedMax()>before.weightedMax()+1e-12)throw new AssertionError("weighted regression");
   var accepted=selected.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
   new PlacementValidator().validate(result.best().plan(),0,List.of(),accepted,result.best().geometry());
   if(length==0&&objective==BalanceObjective.CENTER_OFFSET&&scenario.startsWith("CAP_")){
    double limit=switch(scenario){case "CAP_SMALL"->0.00014430;case "CAP_MEDIUM"->0.0;default->0.00006122;};
    if(after.centerMax()>limit+1e-9)throw new AssertionError("passenger balance regression "+scenario+" "+after.centerMax());checks++;
   }
   String profileName=V63Tests.profile(profile), layout=length==0?"OPEN":"CASING_L5000";
   String key=String.join("/",scenario,profileName,layout,objective.toString());
   V67Matrix.auditTo(clearance,key,result.best());
   for(var p:result.best().plan().result().placements()) { var v=p.vehicle();
    positions.printf(Locale.ROOT,"%s,%s,%s,%s,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.9f,%.9f,%s%n",scenario,profileName,layout,objective,v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),p.lane(),p.x(),p.z(),p.loadingOrder());
   }
   for(var segment:after.segments()) legs.printf(Locale.ROOT,"%s,%s,%s,%s,%d,%.3f,%.9f,%.9f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f,%.12f,%.12f%n",scenario,profileName,layout,objective,segment.stop(),segment.weightKg(),segment.gxMm(),segment.gzMm(),segment.ex(),segment.ez(),segment.centerScore(),segment.mxKgM(),segment.mzKgM(),segment.weightedX(),segment.weightedZ(),segment.weightedScore());
   var lp=result.best(); var actualDeck=lp.plan().deck();
   for(int i=0;i<actualDeck.lanes();i++) {double x=lp.geometry().laneCenters().get(i); lanes.printf(Locale.ROOT,"%s,%s,%s,%s,%d,%.9f,%.3f,%.3f%n",scenario,profileName,layout,objective,i,x,(double)actualDeck.laneWidth(i),lp.geometry().accessibleEnd(actualDeck,x,actualDeck.laneWidth(i)));}
   rows.add(String.format(Locale.ROOT,"%s,%s,%s,AUTO,%s,%d,\"%s\",%d,100000,%d,%d,%d,%s,%.12f,%.12f,%.12f,%.12f,%.3f,%.3f,%.3f,%.3f,%.3f,true,PASS,STRAIGHT_LANE_ONLY",scenario,V63Tests.profile(profile),length==0?"OPEN":"CASING_L5000",objective,accepted.size(),expected,selected.evaluated(),result.evaluated(),result.valid(),result.invalid(),result.limitReached(),before.centerMax(),after.centerMax(),before.weightedMax(),after.weightedMax(),before.maxAbsMx(),after.maxAbsMx(),before.maxAbsMz(),after.maxAbsMz(),result.elapsedNanos()/1e6));
   cases++;if(cases%12==0){System.out.println("PASS refinement cases="+cases);System.out.flush();}
  }
  }
  Files.write(output,rows);System.out.println("PASS same-set refinement cases="+cases+" passenger_balance_assertions="+checks);
 }
}
