package com.project.rampway.stowage;

import java.nio.file.*;
import java.util.*;

/** 수용 정책을 먼저 적용한 뒤 확정된 승용차 집합이 새 목표에서 보존되는지 확인한다. */
public final class V65Capacity {
 public static void main(String[] args)throws Exception {
  var lines=new ArrayList<String>();
  lines.add("profile,type,requested_count,strategy,accepted_count,baseline_Ew,result_Ew,time_ms,status");
  int checks=0;
  for(int profile=0;profile<2;profile++)for(int type=0;type<3;type++)for(int extra=0;extra<=1;extra++) {
   int maximum=new int[]{35,30,20}[type],requested=maximum+extra;
   int[] counts=new int[15];counts[type]=requested;
   var input=V63Tests.repeat(counts,profile,true);var deck=V63Tests.deck(1);
   var original=new AdaptiveStowagePlanner().initial(deck,0,input,PlacementStrategy.AUTO,false,null).plan();
   if(original.result().placements().size()!=maximum)throw new AssertionError("capacity baseline "+type);
   var accepted=original.result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
   var r=original.result();var baseline=new DynamicPlanner.Plan(original.deck(),new StowageEngine.Result(r.placements(),List.of(),r.kg(),r.momentKgM()));
   for(var strategy:List.of(PlacementStrategy.CAPACITY_FIRST,PlacementStrategy.AUTO)) {
    var optimizer=new SameSetBalanceOptimizer(LoadingGroupPolicy.DEFAULT,AdaptiveStowagePlanner.Config.defaults(),500,2);
    var out=optimizer.optimize(deck,0,accepted,baseline,V63Tests.BUDGET,strategy,BalanceObjective.MASS_WEIGHTED_MOMENT);
    new PlacementValidator().validate(out.plan(),0,List.of(),accepted);
    if(out.plan().result().placements().size()!=maximum || out.finalMetrics().weightedMax()>out.baselineMetrics().weightedMax()+1e-12)throw new AssertionError("fixed capacity "+type);
    lines.add(String.format(Locale.ROOT,"%s,%s,%d,%s,%d,%.12f,%.12f,%.3f,PASS",V63Tests.profile(profile),VehicleType.values()[type],requested,strategy,maximum,out.baselineMetrics().weightedMax(),out.finalMetrics().weightedMax(),out.elapsedNanos()/1e6));
    checks++;
   }
  }
  Files.write(Path.of(args[0]),lines);System.out.println("PASS capacity fixed-set checks="+checks);
 }
}
