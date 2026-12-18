package com.project.rampway.stowage;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
/** Times the prior complete candidate and subsequent fixed-set search separately. */
public final class V681SeedTiming {
 public static void main(String[] args)throws Exception{
  int checks=0;try(var out=new PrintWriter(Files.newBufferedWriter(Path.of(args[0])))){
   out.println("layout_id,profile,scenario,objective,expected_count,placed_ids,seed_source,seed_generation_calls,seed_generation_ms,seed_status,setup_ms,engine_calls,search_ms,validation_ms,total_wall_ms,status,validation");
   for(int profile=0;profile<2;profile++)for(String scenario:List.of("DEMAND_2","FIXED9"))for(var objective:BalanceObjective.values()){
    var input=V681Experiment.input(scenario,profile);var deck=V681Layout.deck(1,List.of(1835,1835,1835));var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277);long start=System.nanoTime();
    var first=planner.begin(deck,0,input,V681Layout.casing(deck),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,null);var before=first.advance(1000);if(before.best()==null)throw new AssertionError("seed missing");long seedNanos=System.nanoTime()-start;
    var fixed=first.lockSelected(objective);var stage=fixed.advance(1000);var lp=stage.best();var valid=FixedSetValidation.verify(input,lp,0,LoadingGroupPolicy.DEFAULT);if(!valid.overallSuccess())throw new AssertionError("fixed set or seed invalid");
    out.printf(Locale.ROOT,"DECK_B,%s,%s,%s,%d,%s,VALIDATED_FIXED_PLAN,%d,%.3f,%s,%.3f,%d,%.3f,%.3f,%.3f,%s,PASS%n",V63Tests.profile(profile),scenario,objective,input.size(),V681Experiment.q(V681Experiment.ids(lp)),before.evaluated(),seedNanos/1e6,stage.seedStatus(),stage.setupNanos()/1e6,stage.evaluated(),stage.cumulativeNanos()/1e6,stage.validationNanos()/1e6,(System.nanoTime()-start)/1e6,stage.status());checks++;
   }
  }
  System.out.println("PASS seed timing fixed sets="+checks);
 }
}
