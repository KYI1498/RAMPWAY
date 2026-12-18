package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
/** 고정 9대의 반복 실행 시간과 결과 재현성. */
public final class V64Repeat {
 public static void main(String[] args) throws Exception {
  var lines=new ArrayList<String>();
  for(var strategy:PlacementStrategy.values()) {
   double[] ms=new double[3]; DynamicPlanner.Plan previous=null;
   for(int i=0;i<ms.length;i++) {
    var result=new AdaptiveStowagePlanner().initial(V63Tests.deck(1),0,V63Tests.fixed9(0),strategy,true,null);
    if(previous!=null && !previous.equals(result.plan()))throw new AssertionError("repeat differs "+strategy);
    previous=result.plan();ms[i]=result.elapsedNanos()/1e6;
   }
   Arrays.sort(ms); lines.add(String.format(Locale.ROOT,"%s repeats=3 median_ms=%.3f max_ms=%.3f",strategy,ms[1],ms[2]));
  }
  Files.write(Path.of(args[0]),lines);System.out.println("PASS repeated strategy plans=12");
 }
}
