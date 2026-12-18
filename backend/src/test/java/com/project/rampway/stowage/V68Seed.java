package com.project.rampway.stowage;
import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
/** Revalidates actual HEIGHT_OFF results and attempts the identical ID set. */
public final class V68Seed {
 public static void main(String[] args)throws Exception{
  Path out=Path.of(args[0]);int cases=0,rejected=0,accepted=0,fixedFound=0,fixedMissing=0;
  try(var w=new PrintWriter(Files.newBufferedWriter(out.resolve("height-seed-results.csv")));var f=new PrintWriter(Files.newBufferedWriter(out.resolve("height-fixed-set-results.csv")))){
   w.println("scenario,profile,layout_id,policy,mode,target_budget,engine_calls,seed_status,seed_count,seed_ids,placed_count,placed_ids,termination,setup_ms,seed_generation_ms,stage_ms,cumulative_search_ms,validation_ms,on_wall_ms,wall_total_ms,validation");
   f.println("scenario,profile,layout_id,objective,expected_count,expected_ids,target_budget,actual_calls,seed_status,termination,placed_count,placed_ids,E_max,Ew_max,Mx_max,Mz_max,setup_ms,search_ms,validation_ms,validation");
   for(int profile=0;profile<2;profile++)for(String name:V68Experiment.CORE){
    var input=V67Archive.requested(name,profile);var d=V671Layout.deck(V63Tests.BUDGET,List.of(1835,1835,1835));var obs=V671Layout.defaultCasing(d);var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET);
    long start=System.nanoTime();var off=planner.begin(d,0,input,obs,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null,V68Layout.heightOff());var prior=off.advance(10000);long seedNanos=System.nanoTime()-start;
    var seed=new RecoveryPlanner.Seed(prior.best(),input,LoadingGroupPolicy.DEFAULT);long onStart=System.nanoTime();var on=planner.begin(d,0,input,obs,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,seed);String status=on.seedStatus();if(status.startsWith("REJECTED"))rejected++;else if(status.equals("ACCEPTED"))accepted++;else throw new AssertionError(status);
    RecoveryPlanner.Stage prev=null;
    for(int budget:new int[]{450,1000,3000,10000}){
     var stage=on.advance(budget);if(prev!=null&&stage.best().plan().result().placements().size()<prev.best().plan().result().placements().size())throw new AssertionError("incumbent loss");
     new PlacementValidator().validate(stage.best().plan(),0,List.of(),input,stage.best().geometry());
     w.printf(Locale.ROOT,"%s,%s,CASING_L7000,STERN_3000,HEIGHT_OFF_SEED,%d,%d,%s,%d,\"%s\",%d,\"%s\",%s,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,%.3f,PASS%n",name,V63Tests.profile(profile),budget,stage.evaluated(),stage.seedStatus(),prior.best().plan().result().placements().size(),V68Experiment.ids(prior.best()),stage.best().plan().result().placements().size(),V68Experiment.ids(stage.best()),stage.status(),stage.setupNanos()/1e6,seedNanos/1e6,stage.stageNanos()/1e6,stage.cumulativeNanos()/1e6,stage.validationNanos()/1e6,(System.nanoTime()-onStart)/1e6,(System.nanoTime()-start)/1e6);prev=stage;
    }
    var selected=prior.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();var old=prior.best().plan().result();var clean=new DynamicPlanner.Plan(prior.best().plan().deck(),new StowageEngine.Result(old.placements(),List.of(),old.kg(),old.momentKgM()));var fixedSeed=new RecoveryPlanner.Seed(new CasingPlanner.LayoutPlan(clean,prior.best().geometry()),selected,LoadingGroupPolicy.DEFAULT);
    for(var objective:BalanceObjective.values()){
     var session=planner.begin(d,0,selected,obs,PlacementStrategy.AUTO,objective,true,fixedSeed);var stage=session.advance(10000);var lp=stage.best();
     if(lp==null){f.printf(Locale.ROOT,"%s,%s,CASING_L7000,%s,%d,\"%s\",10000,%d,%s,%s,0,\"\",N/A,N/A,N/A,N/A,%.3f,%.3f,%.3f,NOT_VALIDATED%n",name,V63Tests.profile(profile),objective,selected.size(),V68Experiment.ids(prior.best()),stage.evaluated(),stage.seedStatus(),stage.status(),stage.setupNanos()/1e6,stage.cumulativeNanos()/1e6,stage.validationNanos()/1e6);fixedMissing++;continue;}
     if(!V68Experiment.ids(lp).equals(V68Experiment.ids(prior.best())))throw new AssertionError("fixed IDs changed");new PlacementValidator().validate(lp.plan(),0,List.of(),selected,lp.geometry());var m=MassWeightedBalanceEvaluator.evaluate(lp.plan(),V63Tests.BUDGET,0);
     f.printf(Locale.ROOT,"%s,%s,CASING_L7000,%s,%d,\"%s\",10000,%d,%s,%s,%d,\"%s\",%.12f,%.12f,%.3f,%.3f,%.3f,%.3f,%.3f,PASS%n",name,V63Tests.profile(profile),objective,selected.size(),V68Experiment.ids(prior.best()),stage.evaluated(),stage.seedStatus(),stage.status(),selected.size(),V68Experiment.ids(lp),m.centerMax(),m.weightedMax(),m.maxAbsMx(),m.maxAbsMz(),stage.setupNanos()/1e6,stage.cumulativeNanos()/1e6,stage.validationNanos()/1e6);fixedFound++;
    }
    cases++;System.out.println("PASS height seed "+V63Tests.profile(profile)+" "+name);System.out.flush();
   }
  }
  System.out.println("PASS seed cases="+cases+" accepted="+accepted+" rejected="+rejected+" fixedFound="+fixedFound+" fixedNotFound="+fixedMissing);
 }
}
