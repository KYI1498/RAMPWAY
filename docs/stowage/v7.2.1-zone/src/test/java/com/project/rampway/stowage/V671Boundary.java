package com.project.rampway.stowage;

import java.nio.file.*;
import java.util.*;

/** Boundary values, historical seeds and independently validated 33-car geometry. */
public final class V671Boundary {
 static final List<String> rows=new ArrayList<>();static int checks;
 static void check(boolean yes,String name){checks++;if(!yes)throw new AssertionError(name);}
 static void record(String name,int actual,int required,boolean pass){rows.add("\"SYNTHETIC/"+name+"\",0,"+name+","+actual+","+required+","+(pass?"PASS":"REJECTED_AS_REQUIRED")+",\"boundary test\"");}
 static boolean valid(Runnable action){try{action.run();return true;}catch(IllegalArgumentException|IllegalStateException e){return false;}}
 static DynamicPlanner.Plan plan(StowageEngine.Deck d,List<StowageEngine.Placement> ps){double kg=ps.stream().mapToDouble(p->p.vehicle().kg()).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();return new DynamicPlanner.Plan(d,new StowageEngine.Result(ps,List.of(),kg,mx));}
 static StowageEngine.Deck deck(int wall){return new StowageEngine.Deck(12175,38670,4500,6000,600,wall,175277,List.of(1595));}
 static void validate(StowageEngine.Deck d,DeckGeometry g,List<StowageEngine.Placement> ps){new PlacementValidator().validate(plan(d,ps),0,List.of(),ps.stream().map(StowageEngine.Placement::vehicle).toList(),g);}
 public static void main(String[] args)throws Exception{
  var d=deck(600);var obs=V671Layout.defaultCasing(d).getFirst();var physical=obs.physical();var zone=obs.noParking(d);
  check(physical.minZ()==31370&&physical.maxZ()==38370&&zone.minZ()==30370&&zone.maxZ()==38670&&zone.minX()==-1400&&zone.maxX()==1400,"7m geometry");
  check(Math.abs(zone.areaSquareMetres()-23.24)<1e-9,"zone area");
  for(int wall:new int[]{300,599}){var bad=deck(wall);check(!valid(()->V671Layout.validateDeck(bad)),"wall config");check(!valid(()->DeckGeometry.centered(bad,List.of()).validateFor(bad)),"OPEN rejects wall");check(!valid(()->new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(bad,0,List.of(),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,false,null)),"recovery wall");record("WALL_CONFIG",wall,600,false);}
  var v=V63Tests.vehicle(11,0,0,0,4);double half=v.length()/2.0;
  for(int sign:new int[]{-1,1})for(int gap:new int[]{300,599,600,601}){
   double x=sign*(800+gap+v.width()/2.0);var p=new StowageEngine.Placement(v,0,x,35000,1);var g=new DeckGeometry(List.of(x),List.of(obs));boolean pass=valid(()->validate(d,g,List.of(p)));check(pass==(gap>=600),"side "+gap);record("CASING_SIDE_"+sign,gap,600,pass);
  }
  for(int gap:new int[]{999,1000,1001}){var p=new StowageEngine.Placement(v,0,0,physical.minZ()-gap-half,1);boolean pass=valid(()->validate(d,DeckGeometry.centered(d,List.of(obs)),List.of(p)));check(pass==(gap>=1000),"entry");record("STAIR_ENTRANCE",gap,1000,pass);}
  for(int gap:new int[]{599,600,601}){
   double x=-d.width()/2.0+gap+v.width()/2.0;var p=new StowageEngine.Placement(v,0,x,10000,1);boolean pass=valid(()->validate(d,new DeckGeometry(List.of(x),List.of()),List.of(p)));check(pass==(gap>=600),"wall");record("WALL",gap,600,pass);
   var a=new StowageEngine.Placement(v,0,0,15000,1);var v2=V63Tests.vehicle(12,0,0,0,4);var b=new StowageEngine.Placement(v2,0,0,15000+v.length()+gap,2);boolean pair=valid(()->validate(d,DeckGeometry.centered(d,List.of()),List.of(a,b)));check(pair==(gap>=600),"vehicle");record("VEHICLE_GAP",gap,600,pair);
   var rear=new DeckObstacle("R",DeckObstacle.Type.CASING,new DeckObstacle.Rectangle(-800,800,15000,18000),new DeckObstacle.Clearance(600,600,1000));var rp=new StowageEngine.Placement(v,0,0,18000+gap+half,1);boolean r=!PlacementValidator.overlapsNoParking(rp,rear.noParking(d));check(r==(gap>=600),"rear");record("CASING_REAR",gap,600,r);
   var bulk=new DeckObstacle("B",DeckObstacle.Type.BULKHEAD,new DeckObstacle.Rectangle(-800,800,15000,18000),new DeckObstacle.Clearance(600,600,600));var bp=new StowageEngine.Placement(v,0,800+gap+v.width()/2.0,16500,1);boolean bv=!PlacementValidator.overlapsNoParking(bp,bulk.noParking(d));check(bv==(gap>=600),"bulkhead");record("BULKHEAD",gap,600,bv);
  }
  for(int side:new int[]{300,599}){check(!valid(()->new DeckObstacle("bad",DeckObstacle.Type.CASING,physical,new DeckObstacle.Clearance(side,600,1000))),"side config");record("SIDE_CONFIG",side,600,false);}
  check(!valid(()->new DeckObstacle("bad",DeckObstacle.Type.CASING,physical,new DeckObstacle.Clearance(600,599,1000))),"rear config");
  check(!valid(()->new DeckObstacle("bad",DeckObstacle.Type.CASING,physical,new DeckObstacle.Clearance(600,600,999))),"entry config");
  for(var type:List.of(DeckObstacle.Type.FIRE_EQUIPMENT,DeckObstacle.Type.DESIGNATED_ROUTE)){
   check(!valid(()->new DeckObstacle("hazard",type,physical,new DeckObstacle.Clearance(999,1000,1000))),"hazard config");
   new DeckObstacle("hazard",type,physical,new DeckObstacle.Clearance(1000,1000,1000)); checks++;
  }
  var d5=V671Layout.casing(d,5000);var oldPlacement=new StowageEngine.Placement(v,0,0,32000-half,1);var g5=DeckGeometry.centered(d,d5);validate(d,g5,List.of(oldPlacement));
  var old=new CasingPlanner.LayoutPlan(plan(d,List.of(oldPlacement)),g5);var seed=new RecoveryPlanner.Seed(old,List.of(v),LoadingGroupPolicy.DEFAULT);
  var s=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(v),List.of(obs),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,seed);
  check(s.seedStatus().startsWith("REJECTED"),"5m seed invalid 7m");check(s.advance(100).best()!=null,"recovery after 5m seed");
  var d300=deck(300);double oldX=-6087.5+300+v.width()/2.0;var oldp=new StowageEngine.Placement(v,0,oldX,10000,1);var historical=new CasingPlanner.LayoutPlan(plan(d300,List.of(oldp)),new DeckGeometry(List.of(oldX),List.of()));
  try {
   new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).next(historical,0,List.of(oldp),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET);
   throw new AssertionError("invalid fixed historical layout accepted");
  } catch (IllegalArgumentException ex) { check(ex.getMessage().contains("INCOMPATIBLE_FIXED_LAYOUT"),"fixed conflict reported"); }
  var oldSeed=new RecoveryPlanner.Seed(historical,List.of(v),LoadingGroupPolicy.DEFAULT);var s2=new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,175277).begin(d,0,List.of(v),List.of(),PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,true,oldSeed);
  check(s2.seedStatus().startsWith("REJECTED"),"300 seed rejected at 600");check(s2.advance(100).best()!=null,"recovery after 300 seed");
  var d5lane=new StowageEngine.Deck(12175,38670,4500,6000,600,600,175277,List.of(1595,1595,1595,1595,1595));var g=new DeckGeometry(List.of(-4392.5,-2197.5,0.0,2197.5,4392.5),V671Layout.defaultCasing(d5lane));var ps=new ArrayList<StowageEngine.Placement>();long id=1000;
  for(int lane=0;lane<5;lane++)for(int i=0;i<(lane==2?5:7);i++){var car=V63Tests.vehicle(id++,0,1,0,4);double end=lane==2?30370:38070;ps.add(new StowageEngine.Placement(car,lane,g.laneCenters().get(lane),end-car.length()/2.0-i*(car.length()+600),i+1));}
  check(ps.size()==33,"manual count");validate(d5lane,g,ps);checks++;
  var open=DeckGeometry.centered(d,List.of());
  var inManeuver=new StowageEngine.Placement(v,0,0,6000,1);
  check(!valid(()->validate(d,open,List.of(inManeuver))),"maneuver boundary");
  var pastStern=new StowageEngine.Placement(v,0,0,38670,1);
  check(!valid(()->validate(d,open,List.of(pastStern))),"stern boundary");
  var overweight=new StowageEngine.Vehicle(501,v.type(),v.priority(),v.length(),v.width(),v.height(),175278,0,4);
  var wp=new StowageEngine.Placement(overweight,0,0,10000,1);
  check(!valid(()->validate(d,open,List.of(wp))),"weight capacity");
  var first=new StowageEngine.Placement(v,0,0,10000,1);
  var earlier=V63Tests.vehicle(502,0,0,0,1);
  var second=new StowageEngine.Placement(earlier,0,0,16000,2);
  check(!valid(()->validate(d,open,List.of(first,second))),"exit sequence");
  var moved=new StowageEngine.Placement(v,0,0,11000,1);
  check(!valid(()->new PlacementValidator().validate(plan(d,List.of(moved)),0,List.of(first),List.of(),open)),"fixed moved");
  var tall=new StowageEngine.Vehicle(500,v.type(),v.priority(),v.length(),v.width(),4501,v.kg(),0,4);var tp=new StowageEngine.Placement(tall,0,0,10000,1);check(!valid(()->validate(d,DeckGeometry.centered(d,List.of()),List.of(tp))),"existing height");
  Files.write(Path.of(args[0]),rows);System.out.println("PASS boundary assertions="+checks+" recorded="+rows.size()+" manual33=PASS historical_seed_rejection=PASS height=PASS");
 }
}
