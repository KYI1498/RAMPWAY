package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
public final class V722PlannerTest {
 public static void main(String[] args)throws Exception{
  var archive=new V722Archive(Path.of(args[1]));int checked=0;
  for(var input:V72Inputs.read(Path.of(args[0])))if(input.f().name().equals("S2")){
   var f=input.f();var original=archive.load(f);var old=ZonePlan.route(f,original);var baseline=ZonePlan.value(original);
   for(var policy:FreeSpacePlanner.Protection.values()){
    var result=FreeSpacePlanner.optimize(f,original,old,policy,FreeSpacePlanner.Settings.defaults());FreeSpaceVoyage.verifyReplay(f,result.schedule(),result.proof());
    if(policy==FreeSpacePlanner.Protection.LATERAL_PROTECTED&&!result.value().eligible(baseline,false))throw new AssertionError("lateral regression");
    if(policy==FreeSpacePlanner.Protection.STRICT_PER_LEG&&!result.value().eligible(baseline,true))throw new AssertionError("per-leg regression");
    if(!result.proof().fixtureHash().equals(f.fingerprint()))throw new AssertionError("fixture fingerprint");checked++;
   }
  }
  System.out.println("PASS production planner S2 cases="+checked+" policies=3");
 }
}
