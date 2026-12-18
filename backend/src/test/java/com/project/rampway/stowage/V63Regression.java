package com.project.rampway.stowage;
import java.util.*;
public final class V63Regression {
 public static void main(String[] args) {
  int fail=0;
  for(int profile=0;profile<2;profile++) {
   var cars=V63Tests.fixed9(profile);var old=V63Tests.baseline(cars,true,0.8);
   V63Tests.VALIDATOR.validate(old,0,List.of(),cars);
   var current=new DynamicPlanner().initial(V63Tests.deck(.8),0,cars);
   V63Tests.VALIDATOR.validate(current,0,List.of(),cars);
   if(current.result().placements().size()!=9)throw new AssertionError("fixed set not preserved");
   double before=BalanceEvaluator.evaluate(old).voyageBalanceScore();double after=BalanceEvaluator.evaluate(current).voyageBalanceScore();
   var refined=PlanRefiner.refine(old,0,cars,250,5);
   V63Tests.VALIDATOR.validate(refined,0,List.of(),cars);
   System.out.printf(Locale.ROOT,"REFERENCE_REFINED %s maxE=%.8f%n",V63Tests.profile(profile),BalanceEvaluator.evaluate(refined).voyageBalanceScore());
   boolean better=after<=before+1e-12;
   System.out.printf(Locale.ROOT,"%s fixed9 %s baseline=%.8f current=%.8f change=%.2f%%%n",better?"PASS":"FAIL",V63Tests.profile(profile),before,after,100*(after-before)/before);
   if(!better)fail++;
  }
  System.out.println("REGRESSION_TOTAL pass="+(2-fail)+" fail="+fail);if(fail>0)System.exit(1);
 }
}
