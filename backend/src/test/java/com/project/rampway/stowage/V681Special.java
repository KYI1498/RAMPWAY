package com.project.rampway.stowage;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
/** Separate single/mixed examples, not a claim about approved ship configurations. */
public final class V681Special {
 public static void main(String[] args)throws Exception{
  int cases=0;
  try(var out=new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))){
   out.println("layout_id,profile,scenario,input_count,placed_count,placed_ids,rejections,engine_calls,termination,loaded_kg,E_max,Ew_max,validation");
   for(int profile=0;profile<2;profile++)for(String scenario:List.of("TRUCK5_13","MIXER_5","TANKER_4","BUS_2","BUS_PLUS_CARS","PUMP_1","TRAILER_1")){
    int[] count=new int[15];switch(scenario){case "TRUCK5_13"->count[3]=13;case "MIXER_5"->count[9]=5;case "TANKER_4"->count[14]=4;case "BUS_2"->count[6]=2;case "BUS_PLUS_CARS"->{count[6]=1;count[0]=8;}case "PUMP_1"->count[10]=1;case "TRAILER_1"->count[13]=1;default->throw new IllegalStateException();}
    var input=V63Tests.repeat(count,profile,true);var deck=V681Layout.deck(1,List.of(1835,1835,1835));var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(deck,0,input,V681Layout.casing(deck),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null);var stage=session.advance(1000);if(stage.best()==null)throw new AssertionError(scenario);
    var lp=stage.best();new PlacementValidator().validate(lp.plan(),0,List.of(),input,lp.geometry());int n=lp.plan().result().placements().size();if(scenario.equals("MIXER_5")&&n>4)throw new AssertionError("mixer group");if(scenario.equals("TRUCK5_13")&&n>12)throw new AssertionError("medium group");if(scenario.equals("TANKER_4")&&n>3)throw new AssertionError("tanker group");
    var m=MassWeightedBalanceEvaluator.evaluate(lp.plan(),175277,0);String reject=lp.plan().result().rejected().stream().map(x->x.id()+":"+x.reason()).collect(java.util.stream.Collectors.joining("|"));
    out.printf(Locale.ROOT,"DECK_B,%s,%s,%d,%d,%s,%s,%d,%s,%.3f,%.12f,%.12f,PASS%n",V63Tests.profile(profile),scenario,input.size(),n,V681Experiment.q(V681Experiment.ids(lp)),V681Experiment.q(reject),stage.evaluated(),stage.status(),lp.plan().result().kg(),m.centerMax(),m.weightedMax());cases++;
   }
  }
  System.out.println("PASS special fixtures="+cases+" group limits preserved");
 }
}
