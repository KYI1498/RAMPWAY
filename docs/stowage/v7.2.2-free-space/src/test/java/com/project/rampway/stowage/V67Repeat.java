package com.project.rampway.stowage;
import java.util.*;
/** 같은 입력, 누적 재개와 단일 실행의 결과 및 카운터를 비교한다. */
public final class V67Repeat {
 public static void main(String[] args){int checks=0;
  for(int length:new int[]{0,3000,5000,7000})for(var objective:BalanceObjective.values()){
   var deck=V66Fixtures.deck(300,1);var input=V63Tests.mixed(1);var obstacles=V66Fixtures.obstacles(deck,length);var planner=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET);
   var incremental=planner.begin(deck,0,input,obstacles,PlacementStrategy.AUTO,objective,false,null);incremental.advance(450);var a=incremental.advance(1000);
   var direct=planner.begin(deck,0,input,obstacles,PlacementStrategy.AUTO,objective,false,null).advance(1000);
   if(!a.best().equals(direct.best())||a.evaluated()!=direct.evaluated()||a.duplicate()!=direct.duplicate()||a.valid()!=direct.valid()||a.invalid()!=direct.invalid())throw new AssertionError("resume differs length="+length+" objective="+objective);
   new PlacementValidator().validate(a.best().plan(),0,List.of(),input,a.best().geometry());checks++;
  }
  System.out.println("PASS deterministic resume cases="+checks);
 }
}
