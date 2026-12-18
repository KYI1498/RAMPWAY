package com.project.rampway.stowage;
import java.util.List;
/** 같은 입력의 차선과 차량 좌표가 재현되는지 확인한다. */
public final class V66Repeat {
 public static void main(String[] args){
  var input=V63Tests.mixed(1);
  for(int length:new int[]{0,3000,5000,7000}) {
   var d=V66Fixtures.deck(300,1);var planner=new CasingPlanner(LoadingGroupPolicy.DEFAULT,450,V63Tests.BUDGET);
   var a=planner.initial(d,0,input,V66Fixtures.obstacles(d,length),PlacementStrategy.AUTO,BalanceObjective.MASS_WEIGHTED_MOMENT,false,null);
   var b=planner.initial(d,0,input,V66Fixtures.obstacles(d,length),PlacementStrategy.AUTO,BalanceObjective.MASS_WEIGHTED_MOMENT,false,null);
   if(!a.result().equals(b.result()) || a.exploredCandidates()!=b.exploredCandidates() || a.limitReached()!=b.limitReached())throw new AssertionError("nondeterministic layout "+length);
   new PlacementValidator().validate(a.result().plan(),0,List.of(),input,a.result().geometry());
   System.out.printf(java.util.Locale.ROOT,"REPEAT layout=%d time_ms=%.3f/%.3f candidates=%d%n",length,a.elapsedNanos()/1e6,b.elapsedNanos()/1e6,a.exploredCandidates());
  }
  System.out.println("PASS repeat layouts=4 with same plan, coordinates, candidate count and limit status");
 }
}
