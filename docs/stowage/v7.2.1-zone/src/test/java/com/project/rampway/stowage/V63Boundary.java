package com.project.rampway.stowage;
import java.util.*;
public final class V63Boundary {
 static int pass=0,fail=0;
 interface Test {void run();}
 static void t(String name,Test x){try{x.run();pass++;System.out.println("PASS "+name);}catch(Throwable e){fail++;System.out.println("FAIL "+name+" "+e);}}
 static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
 static void invalid(Runnable r){try{r.run();throw new AssertionError("accepted invalid");}catch(IllegalStateException|IllegalArgumentException expected){}}
 static StowageEngine.Vehicle v(long id,double kg,int exit){return new StowageEngine.Vehicle(id,VehicleType.MEDIUM,PriorityType.GENERAL,4000,1800,1450,kg,0,exit);}
 static StowageEngine.Deck d(double maxKg){return new StowageEngine.Deck(12175,38670,4500,6000,600,300,maxKg,List.of(1800));}
 static StowageEngine.Result result(List<StowageEngine.Placement> ps){return new StowageEngine.Result(ps,List.of(),ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),ps.stream().mapToDouble(StowageEngine::moment).sum());}
 static void validate(StowageEngine.Deck d,List<StowageEngine.Placement> ps,List<StowageEngine.Placement> fixed,List<StowageEngine.Vehicle> in){new PlacementValidator().validate(new DynamicPlanner.Plan(d,result(ps)),0,fixed,in);}
 public static void main(String[] args){
  t("weight equal, below, above and single overweight SYNTHETIC",()->{var engine=new StowageEngine();var deck=d(10000);for(double weight:new double[]{9999.99,10000,10000.01}){var car=v(1,weight,4);var r=engine.plan(deck,0,List.of(),List.of(car));new PlacementValidator().validate(new DynamicPlanner.Plan(deck,r),0,List.of(),List.of(car));check(r.placements().size()==(weight<=10000?1:0),"weight="+weight);if(weight>10000)check(r.rejected().getFirst().reason().equals("WEIGHT_LIMIT"),"reason");}});
  t("clearance exactly 600 accepted, 599 rejected",()->{var deck=d(10000);var a=v(1,1000,4);var b=v(2,1000,4);var p=new StowageEngine.Placement(a,0,0,20000.0,1);var q=new StowageEngine.Placement(b,0,0,24600.0,2);validate(deck,List.of(p,q),List.of(),List.of(a,b));var bad=new StowageEngine.Placement(b,0,0,24599.0,2);invalid(()->validate(deck,List.of(p,bad),List.of(),List.of(a,b)));});
  t("width height length and maneuver boundaries",()->{var deck=d(100000);var good=v(1,1000,4);var p=new StowageEngine.Placement(good,0,0,8300.0,1);validate(deck,List.of(p),List.of(),List.of(good));invalid(()->validate(deck,List.of(new StowageEngine.Placement(good,0,0,8299.9,1)),List.of(),List.of(good)));
   for(int which=0;which<3;which++){var too=new StowageEngine.Vehicle(10+which,VehicleType.MEDIUM,PriorityType.GENERAL,which==0?32071:4000,which==1?1801:1800,which==2?4501:1450,1000,0,4);var r=new StowageEngine().plan(deck,0,List.of(),List.of(too));new PlacementValidator().validate(new DynamicPlanner.Plan(deck,r),0,List.of(),List.of(too));check(r.placements().isEmpty(),"dimension "+which);}});
  t("exact maximum length, width and height accepted",()->{var deck=d(10000);var exact=new StowageEngine.Vehicle(9,VehicleType.MEDIUM,PriorityType.GENERAL,32070,1800,4500,1000,0,4);var engine=new StowageEngine();var r=engine.plan(deck,0,List.of(),List.of(exact));new PlacementValidator().validate(new DynamicPlanner.Plan(deck,r),0,List.of(),List.of(exact));check(r.placements().size()==1,"exact dimensions");});
  t("duplicate IDs rejected",()->{var car=v(1,1000,4);invalid(()->new StowageEngine().plan(d(10000),0,List.of(),List.of(car,car)));});
  t("unloading order violation rejected",()->{var a=v(1,1000,1);var b=v(2,1000,4);var p=new StowageEngine.Placement(a,0,0,24600.0,1);var q=new StowageEngine.Placement(b,0,0,20000.0,2);invalid(()->validate(d(10000),List.of(p,q),List.of(),List.of(a,b)));});
  t("fixed position moved rejected",()->{var a=v(1,1000,4);var fixed=new StowageEngine.Placement(a,0,0,20000,1);var moved=new StowageEngine.Placement(a,0,0,20100,1);invalid(()->validate(d(10000),List.of(moved),List.of(fixed),List.of()));});
  t("deterministic fixed9",()->{var cars=V63Tests.fixed9(0);var planner=new DynamicPlanner();var a=planner.initial(V63Tests.deck(1),0,cars);var b=planner.initial(V63Tests.deck(1),0,cars);check(a.equals(b),"different plans");});
  t("wide lane not independently penalized",()->{var a=v(1,1000,4);var narrow=d(10000);var wide=new StowageEngine.Deck(12175,38670,4500,6000,600,300,10000,List.of(3340));var p=new StowageEngine.Placement(a,0,0,22335,1);var x=new DynamicPlanner.Plan(narrow,result(List.of(p)));var y=new DynamicPlanner.Plan(wide,result(List.of(p)));validate(narrow,List.of(p),List.of(),List.of(a));validate(wide,List.of(p),List.of(),List.of(a));check(!PlanComparator.better(x,y)&&!PlanComparator.better(y,x),"width alone changed ranking");});
  System.out.printf("BOUNDARY_TOTAL pass=%d fail=%d%n",pass,fail);if(fail>0)System.exit(1);
 }
}
