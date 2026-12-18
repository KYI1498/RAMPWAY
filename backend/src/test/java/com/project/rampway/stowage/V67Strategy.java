package com.project.rampway.stowage;

import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 네 전략과 두 완성 계획 목표를 같은 입력으로 검증한다. */
public final class V67Strategy {
 static String ids(CasingPlanner.LayoutPlan p){return p.plan().result().placements().stream().map(x->x.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
 public static void main(String[] args)throws Exception {
  var out=new ArrayList<String>();out.add("scenario,profile,layout_id,wall_gap_mm,cap_ratio,strategy,objective,admission_count,admission_ids,locked_count,locked_ids,admission_calls,balance_calls,E,Ew,max_abs_Mx,max_abs_Mz,admission_status,balance_status,validation,path_validation");int count=0;
  for(String scenario:List.of("MIXED15","DEMAND_1","DEMAND_2"))for(int length:new int[]{0,5000})for(var strategy:PlacementStrategy.values())for(var objective:BalanceObjective.values()){
   var input=V67Archive.requested(scenario,1);var deck=V66Fixtures.deck(300,1);var obstacles=V66Fixtures.obstacles(deck,length);
   var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET).begin(deck,0,input,obstacles,strategy,objective,false,null);
   var admission=session.advance(450);if(admission.best()==null)throw new AssertionError("missing admission");var locked=session.lockSelected(objective);var balanced=locked.advance(1000);
   if(balanced.best()==null||!ids(admission.best()).equals(ids(balanced.best())))throw new AssertionError("locked ID changed");
   var accepted=admission.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
   new PlacementValidator().validate(balanced.best().plan(),0,List.of(),accepted,balanced.best().geometry());
   var m=MassWeightedBalanceEvaluator.evaluate(balanced.best().plan(),V63Tests.BUDGET,0);
   out.add(String.format(Locale.ROOT,"%s,PDF_REFERENCE,%s,300,1.00,%s,%s,%d,\"%s\",%d,\"%s\",%d,%d,%.12f,%.12f,%.3f,%.3f,%s,%s,PASS,STRAIGHT_LANE_ONLY",scenario,length==0?"OPEN":"CASING_L5000",strategy,objective,accepted.size(),ids(admission.best()),balanced.best().plan().result().placements().size(),ids(balanced.best()),admission.evaluated(),balanced.evaluated(),m.centerMax(),m.weightedMax(),m.maxAbsMx(),m.maxAbsMz(),admission.status(),balanced.status()));count++;
  }
  Files.write(Path.of(args[0]),out);System.out.println("PASS four strategies/two objectives locked-set cases="+count);
 }
}
