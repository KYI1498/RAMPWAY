package com.project.rampway.stowage;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
/** All existing strategies/objectives and cap ratios on identical B fixtures. */
public final class V681Strategy {
 public static void main(String[] args)throws Exception {
  int checked=0;try(var out=new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))){
   out.println("layout_id,profile,scenario,cap_ratio,strategy,phase,objective,input_count,placed_count,placed_ids,engine_calls,termination,E_max,Ew_max,max_abs_Mx,max_abs_Mz,same_vehicle_set,setup_ms,search_ms,validation_ms,wall_ms,validation");
   for(int profile=0;profile<2;profile++)for(double cap:new double[]{.8,.85,.9,.95,1})for(var strategy:PlacementStrategy.values()){
    var input=V63Tests.mixed(profile);var deck=V681Layout.deck(cap,List.of(1835,1835,1835));var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277);long start=System.nanoTime();
    var admission=planner.begin(deck,0,input,V681Layout.casing(deck),strategy,BalanceObjective.CENTER_OFFSET,false,null);var a=admission.advance(450);if(a.best()==null)throw new AssertionError("missing admission");new PlacementValidator().validate(a.best().plan(),0,List.of(),input,a.best().geometry());
    String expected=V681Experiment.ids(a.best());
    for(var objective:BalanceObjective.values()){
     var fixed=admission.lockSelected(objective);var r=fixed.advance(450);if(r.best()==null||!expected.equals(V681Experiment.ids(r.best())))throw new AssertionError("fixed IDs changed");var accepted=a.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();new PlacementValidator().validate(r.best().plan(),0,List.of(),accepted,r.best().geometry());var m=MassWeightedBalanceEvaluator.evaluate(r.best().plan(),175277,0);
     out.printf(Locale.ROOT,"DECK_B,%s,MIXED15,%.2f,%s,FIXED_SET,%s,%d,%d,%s,%d,%s,%.12f,%.12f,%.3f,%.3f,true,%.3f,%.3f,%.3f,%.3f,PASS%n",V63Tests.profile(profile),cap,strategy,objective,accepted.size(),accepted.size(),V681Experiment.q(expected),r.evaluated(),r.status(),m.centerMax(),m.weightedMax(),m.maxAbsMx(),m.maxAbsMz(),r.setupNanos()/1e6,r.cumulativeNanos()/1e6,r.validationNanos()/1e6,(System.nanoTime()-start)/1e6);checked++;
    }
   }
  }
  System.out.println("PASS strategies fixed-set="+checked+" caps=0.80/0.85/0.90/0.95/1.00");
 }
}
