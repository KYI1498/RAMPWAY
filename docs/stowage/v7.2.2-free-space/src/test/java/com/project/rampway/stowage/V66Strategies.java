package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** 동일 조건에서 V6.4 네 전략과 V6.5 두 목표의 장애물 배치를 비교한다. */
public final class V66Strategies {
 public static void main(String[] args)throws Exception {
  var lines=new ArrayList<String>();
  lines.add("scenario,layout_id,strategy,objective,input_count,placed_count,placed_ids,kg,max_E,max_Ew,max_abs_Mx,max_abs_Mz,time_ms,explored,limit_reached,search_status,validation,path_validation,profile,cap_ratio,wall_gap_mm,clearance_policy_id,phase,seed");
  int count=0;
  for(String scenario:List.of("MIXED15","DEMAND_2"))for(int length:new int[]{0,3000,5000,7000})for(var strategy:PlacementStrategy.values())for(var objective:BalanceObjective.values()) {
   int[] c={4,4,2,2,2,0,0,1,0,1};var input=scenario.equals("MIXED15")?V63Tests.mixed(1):V63Tests.repeat(c,1,false);
   var deck=V66Fixtures.deck(300,1);var out=new CasingPlanner(LoadingGroupPolicy.DEFAULT,450,V63Tests.BUDGET).initial(deck,0,input,V66Fixtures.obstacles(deck,length),strategy,objective,false,null);
   if(out.result()==null)throw new AssertionError("No candidate "+scenario);
   var p=out.result().plan();new PlacementValidator().validate(p,0,List.of(),input,out.result().geometry());
   var m=MassWeightedBalanceEvaluator.evaluate(p,V63Tests.BUDGET,0);
   String ids=p.result().placements().stream().map(x->x.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));
   lines.add(String.format(Locale.ROOT,"%s,%s,%s,%s,%d,%d,%s,%.3f,%.9f,%.9f,%.3f,%.3f,%.3f,%d,%s,%s,PASS,STRAIGHT_LANE_ONLY,PDF_REFERENCE,1.00,300,DIR_600_600_1000,ADMISSION,N/A",
     scenario,length==0?"OPEN":"CASING_L"+length,strategy,objective,input.size(),p.result().placements().size(),ids,p.result().kg(),m.centerMax(),m.weightedMax(),m.maxAbsMx(),m.maxAbsMz(),out.elapsedNanos()/1e6,out.exploredCandidates(),out.limitReached(),out.status()));count++;
  }
  Files.write(Path.of(args[0]),lines);System.out.println("PASS four strategies and two objectives rows="+count);
 }
}
