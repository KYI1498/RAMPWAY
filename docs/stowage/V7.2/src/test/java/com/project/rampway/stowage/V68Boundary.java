package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;

/** Boundary tests use validator and engine separately; exact contact is allowed. */
public final class V68Boundary {
 static int checks;static List<String> rows=new ArrayList<>();
 static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 static boolean valid(Runnable r){try{r.run();return true;}catch(IllegalArgumentException|IllegalStateException e){return false;}}
 static StowageEngine.Vehicle car(long id,int height){return new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,3595,1595,height,1000,0,4);}
 static DynamicPlanner.Plan plan(StowageEngine.Deck d,StowageEngine.Placement p){return new DynamicPlanner.Plan(d,new StowageEngine.Result(List.of(p),List.of(),p.vehicle().kg(),StowageEngine.moment(p)));}
 static void test(String name,StowageEngine.Deck d,DeckGeometry g,StowageEngine.Vehicle v,double z,boolean expect){
  var p=new StowageEngine.Placement(v,0,0,z,1);boolean result=valid(()->new PlacementValidator().validate(plan(d,p),0,List.of(),List.of(v),g));
  check(result==expect,name);check(g.allowsHeight(p)==expect,name+" engine geometry");
  rows.add(String.format(Locale.ROOT,"SYNTHETIC/%s,%d,%d,COVERED_STERN,3000,%.3f,%.3f,%.3f,%.3f,%s,%s,%s,%s",name,v.id(),v.height(),p.x()-v.width()/2.0,p.x()+v.width()/2.0,z-v.length()/2.0,z+v.length()/2.0,z+v.length()/2.0>19335,expect?"PASS":"REJECT",result?"PASS":"REJECT",expect?"":"HEIGHT_LIMIT"));
 }
 public static void main(String[] args)throws Exception{
  var d=V671Layout.deck(175277,List.of(1595));var g=new DeckGeometry(List.of(0.0),List.of(),V68Layout.stern(d));
  test("2999_stern",d,g,car(1,2999),25000,true);test("3000_stern",d,g,car(2,3000),25000,true);test("3001_stern",d,g,car(3,3001),25000,false);
  test("3001_open",d,g,car(4,3001),12000,true);test("touch",d,g,car(5,3001),19335-3595/2.0,true);
  test("penetrate_1mm_center_open",d,g,car(6,3001),19336-3595/2.0,false);test("low_spans",d,g,car(7,3000),19335,true);
  for(int h:new int[]{0,-1})check(!valid(()->car(8,h)),"bad height");
  var overlap=new HeightZone("LOWER",-6087.5,6087.5,20000,30000,2500,"SIMULATED",null,null);var multi=new DeckGeometry(List.of(0.0),List.of(),List.of(V68Layout.stern(d).getFirst(),overlap));
  check(!valid(()->new PlacementValidator().validate(plan(d,new StowageEngine.Placement(car(9,2600),0,0,25000,1)),0,List.of(),List.of(car(9,2600)),multi)),"overlap min height");
  for(int type:new int[]{10,13}){var v=V63Tests.vehicle(20+type,type,1,0,4);var dd=V671Layout.deck(175277,List.of(v.width()));var gg=new DeckGeometry(List.of(0.0),List.of(),V68Layout.stern(dd));var r=new StowageEngine().plan(dd,0,List.of(),List.of(v),gg);check(r.placements().isEmpty()&&r.rejected().getFirst().reason().equals("HEIGHT_ZONE_LENGTH_INFEASIBLE"),"length proof "+v.type());
   rows.add("SYNTHETIC/LENGTH_"+v.type()+","+v.id()+","+v.height()+",COVERED_STERN,3000,N/A,N/A,N/A,N/A,N/A,REJECT,REJECT,HEIGHT_ZONE_LENGTH_INFEASIBLE");}
  var partial = new HeightZone("PARTIAL",-1000,1000,19335,38670,3000,"SIMULATED",null,null);
  var longCar=new StowageEngine.Vehicle(49,VehicleType.SMALL,PriorityType.GENERAL,13815,1595,3001,1000,0,4);
  var limited=new StowageEngine().plan(d,0,List.of(),List.of(longCar),new DeckGeometry(List.of(0.0),List.of(),List.of(partial)));
  check(limited.rejected().size()==1 && limited.rejected().getFirst().reason().equals("HEIGHT_LIMIT"),"height rejection diagnosis");
  for(int type:new int[]{6,9,11}){var v=V63Tests.vehicle(50+type,type,1,0,4);var dd=V671Layout.deck(175277,List.of(v.width()));var gg=new DeckGeometry(List.of(0.0),List.of(),V68Layout.stern(dd));var r=new StowageEngine().plan(dd,0,List.of(),List.of(v),gg);check(r.placements().size()==1,"open placement "+v.type());new PlacementValidator().validate(new DynamicPlanner.Plan(dd,r),0,List.of(),List.of(v),gg);checks++;}
  var apiCar=car(79,3001);var directPlanner=new CasingPlanner(LoadingGroupPolicy.DEFAULT,20,175277);
  var apiOff=directPlanner.initial(d,0,List.of(apiCar),List.of(),PlacementStrategy.CAPACITY_FIRST,BalanceObjective.CENTER_OFFSET,true,null,V68Layout.heightOff());
  var apiOn=directPlanner.initial(d,0,List.of(apiCar),List.of(),PlacementStrategy.CAPACITY_FIRST,BalanceObjective.CENTER_OFFSET,true,null);
  check(apiOff.result()!=null && apiOff.result().plan().result().placements().getFirst().z()+apiCar.length()/2.0>19335,"direct height off");
  check(apiOn.result()!=null && apiOn.result().plan().result().placements().getFirst().z()+apiCar.length()/2.0<=19335,"direct default height");
  check(!valid(()->directPlanner.initial(d,0,List.of(apiCar),List.of(),PlacementStrategy.CAPACITY_FIRST,BalanceObjective.CENTER_OFFSET,true,apiOff.result())),"direct seed must be revalidated");
  var high=car(80,3001);var oldp=new StowageEngine.Placement(high,0,0,25000,1);var off=new DeckGeometry(List.of(0.0),List.of());var old=new CasingPlanner.LayoutPlan(plan(d,oldp),off);var seed=new RecoveryPlanner.Seed(old,List.of(high),LoadingGroupPolicy.DEFAULT);
  var session=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(high),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,seed);
  check(session.seedStatus().startsWith("REJECTED"),"off seed rejection");var result=session.advance(20);check(result.best()!=null&&result.best().geometry().allowsHeight(result.best().plan().result().placements().getFirst()),"repair height");
  check(!valid(()->new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).next(old,0,List.of(oldp),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET)),"fixed height conflict");
  var low=car(81,2999);var lowp=new StowageEngine.Placement(low,0,0,25000,1);var lowOld=new CasingPlanner.LayoutPlan(plan(d,lowp),off);var next=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).next(lowOld,0,List.of(lowp),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET);check(next.plan().result().placements().stream().anyMatch(x->x.vehicle().id()==81&&x.z()==lowp.z()),"low fixed unchanged");
  Files.write(Path.of(args[0]),rows);System.out.println("PASS height boundary assertions="+checks+" length-proof=PASS seed/fixed=PASS");
 }
}
