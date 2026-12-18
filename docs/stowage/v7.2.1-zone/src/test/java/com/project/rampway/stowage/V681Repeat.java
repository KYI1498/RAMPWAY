package com.project.rampway.stowage;
import java.util.*;
/** Repeated and resumed runs must produce identical plans and candidate counters. */
public final class V681Repeat {
 public static void main(String[] args){int checks=0;
  for(String model:List.of("LEGACY_DECK_50","DECK_B_HEIGHT_OFF","DECK_B"))for(var objective:BalanceObjective.values()){
   var input=V67Archive.requested("DEMAND_2",1);var deck=V681Experiment.deck(model,1);var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277);var zones=V681Experiment.zones(model,deck);var obs=V671Layout.defaultCasing(deck);
   var stepped=planner.begin(deck,0,input,obs,PlacementStrategy.AUTO,objective,false,null,zones);stepped.advance(450);var a=stepped.advance(1000);
   var b=planner.begin(deck,0,input,obs,PlacementStrategy.AUTO,objective,false,null,zones).advance(1000);
   if(!Objects.equals(a.best(),b.best())||a.evaluated()!=b.evaluated()||a.valid()!=b.valid()||a.invalid()!=b.invalid()||a.duplicate()!=b.duplicate())throw new AssertionError("resume or determinism: "+model+" "+objective);
   new PlacementValidator().validate(a.best().plan(),0,List.of(),input,a.best().geometry());checks++;
  }
  System.out.println("PASS V681 repeat/resume cases="+checks);
 }
}
