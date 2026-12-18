package com.project.rampway.stowage;
import java.util.*;
/** 기준 보호, 입력 변경 거부 및 결정성을 검증한다. */
public final class V65Guard {
 public static void main(String[] args) {
  var input=V63Tests.fixed9(0);var deck=V63Tests.deck(.8);var baseline=V63Tests.baseline(input,true,.8);
  var optimizer=new SameSetBalanceOptimizer(LoadingGroupPolicy.DEFAULT,AdaptiveStowagePlanner.Config.defaults(),500,2);
  var a=optimizer.optimize(deck,0,input,baseline,175277,PlacementStrategy.HYBRID,BalanceObjective.MASS_WEIGHTED_MOMENT);
  var b=optimizer.optimize(deck,0,input,baseline,175277,PlacementStrategy.HYBRID,BalanceObjective.MASS_WEIGHTED_MOMENT);
  if(!a.plan().equals(b.plan())||a.finalMetrics().weightedMax()>a.baselineMetrics().weightedMax()+1e-12)throw new AssertionError("non-deterministic or worse than baseline");
  if(a.plan().result().placements().size()!=input.size())throw new AssertionError("lost fixed vehicle");
  new PlacementValidator().validate(a.plan(),0,List.of(),input);
  var changed=new ArrayList<>(input);var v=changed.getFirst();
  changed.set(0,new StowageEngine.Vehicle(v.id(),v.type(),v.priority(),v.length(),v.width(),v.height(),v.kg()+1,v.board(),v.exit()));
  try{optimizer.optimize(deck,0,changed,baseline,175277,PlacementStrategy.HYBRID,BalanceObjective.MASS_WEIGHTED_MOMENT);throw new AssertionError("changed input accepted");}catch(IllegalArgumentException|IllegalStateException expected){}
  try{optimizer.optimize(V63Tests.deck(1),0,input,baseline,175277,PlacementStrategy.HYBRID,BalanceObjective.MASS_WEIGHTED_MOMENT);throw new AssertionError("changed cap accepted");}catch(IllegalArgumentException expected){}
  try{optimizer.optimize(deck,0,input,baseline,0,PlacementStrategy.HYBRID,BalanceObjective.MASS_WEIGHTED_MOMENT);throw new AssertionError("zero reference accepted");}catch(IllegalArgumentException expected){}
  System.out.printf(Locale.ROOT,"PASS baseline protection, same IDs, changed inputs, cap/ref and repeat; baseline=%.9f result=%.9f%n",a.baselineMetrics().weightedMax(),a.finalMetrics().weightedMax());
 }
}
