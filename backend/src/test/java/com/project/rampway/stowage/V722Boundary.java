package com.project.rampway.stowage;
import java.nio.file.*;
import java.util.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;

/** Synthetic adversarial cases; these are geometric, not driving tests. */
public final class V722Boundary {
 static int checks;static final List<String> rows=new ArrayList<>();
 static void checkCase(boolean ok,String name){checks++;if(!ok)throw new AssertionError(name);rows.add(name+",PASS");}
 static boolean valid(Runnable r){try{r.run();return true;}catch(IllegalArgumentException e){return false;}}
 static StowageEngine.Vehicle v(long id,int width,int length,int height,int exit){return new StowageEngine.Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,length,width,height,1000,0,exit);}
 static Car car(StowageEngine.Vehicle v,double x,double z){return new Car(v,x,z,0,List.of());}
 static FreeSpaceAccess.Proof make(Car c,Collection<Car> live,List<Point> points){return FreeSpaceAccess.proof(0,0,true,c,FreeSpaceAccess.Gate.defaultGate(),live,points);}
 public static void main(String[] args)throws Exception {
  var mover=car(v(1,1000,2000,2000,4),0,20000);var gate=FreeSpaceAccess.Gate.defaultGate();
  var path=List.of(new Point(0,-1000),new Point(0,1000),new Point(0,20000));
  for(int gap:new int[]{599,600,601}){var block=car(v(2,1000,2000,2000,4),1000+gap,10000);var proof=make(mover,List.of(block),path);boolean ok=valid(()->FreeSpaceVerifier.verify(proof,0,0,true,mover,gate,List.of(block)));checkCase(ok==(gap>=600),"vehicle_gap_"+gap);}
  var blocking=car(v(3,1000,2000,2000,4),0,10000);checkCase(!valid(()->FreeSpaceVerifier.verify(make(mover,List.of(blocking),path),0,0,true,mover,gate,List.of(blocking))),"mid_segment_collision");
  var diagonal=car(v(4,1000,2000,2000,4),4000,12000);var diag=List.of(new Point(0,-1000),new Point(0,2000),new Point(4000,12000));var db=car(v(5,1000,2000,2000,4),0,10000);var dp=make(diagonal,List.of(db),diag);
  checkCase(valid(()->FreeSpaceVerifier.verify(dp,0,0,true,diagonal,gate,List.of(db)))&&ZonePlan.clearance(diagonal,diag,List.of(db))<600,"continuous_vs_aabb");
  var badrun=List.of(new Point(0,-1000),new Point(0,1000),new Point(4000,7000),new Point(4000,12000));checkCase(!valid(()->FreeSpaceVerifier.verify(make(diagonal,List.of(),badrun),0,0,true,diagonal,gate,List.of())),"short_lateral_run");
  var bow=ZonePlan.lanes("B",6600,25100,List.of(2490,2490,2490),List.of(-3090d,0d,3090d));
  var stern=ZonePlan.lanes("S",25100,49600,List.of(1900,1900,1900,1900),List.of(-4850d,-2350d,2350d,4850d));
  var unalignedGrid=new Grid(25100,bow,stern);var park=ZonePlan.car(unalignedGrid,v(40,1500,3595,1500,4),2350,33000,2);
  var unaligned=FreeSpaceAccess.plan(0,0,true,park,gate,List.of(),2000,100000);
  checkCase(unaligned.proof()!=null && bow.stream().noneMatch(l->l.x()==unaligned.proof().waypoints().getFirst().x()),"different_bow_stern_lane_centers");
  var shifted=car(v(6,1000,2000,2000,4),2000,25000);var narrow=new FreeSpaceAccess.Gate(-4000,-2000,0);var search=FreeSpaceAccess.plan(0,0,true,shifted,narrow,List.of(),2000,200000);
  checkCase(search.proof()!=null&&search.proof().waypoints().getFirst().x()!=shifted.x(),"gate_not_lane_aligned");
  var budgeted=FreeSpaceAccess.plan(0,0,true,shifted,narrow,List.of(blocking),2,1);
  checkCase(budgeted.proof()==null && budgeted.status().equals("SEARCH_BUDGET_EXHAUSTED"),"budget_exhausted_not_infeasible");
  var tooNarrow=new FreeSpaceAccess.Gate(-400,400,0);checkCase(FreeSpaceAccess.plan(0,0,true,shifted,tooNarrow,List.of(),2000,10000).status().equals("GATE_TOO_NARROW"),"gate_too_narrow");
  var big=car(v(7,11600,2000,2000,4),0,10000);var closed=FreeSpaceAccess.plan(0,0,true,mover,gate,List.of(big),2000,100000);checkCase(closed.proof()==null,"same_lane_blocked");
  var tamper=new FreeSpaceAccess.Proof(dp.stop(),dp.sequence(),dp.entering(),dp.vehicle(),dp.gate(),dp.policy(),dp.snapshotHash(),List.of(new Point(0,-1000),new Point(0,12000)),dp.digest());
  checkCase(!valid(()->FreeSpaceVerifier.verify(tamper,0,0,true,diagonal,gate,List.of(db))),"tampered_waypoint");
  checkCase(!valid(()->FreeSpaceVerifier.verify(dp,0,1,true,diagonal,gate,List.of(db))),"tampered_event_sequence");
  checkCase(!valid(()->FreeSpaceVerifier.verify(dp,0,0,true,diagonal,gate,List.of())),"tampered_snapshot");
  var wcar=car(v(41,1000,2000,2000,4),5301,20000);var wallPath=List.of(new Point(5301,-1000),new Point(5301,1000),new Point(5301,20000));
  checkCase(!valid(()->FreeSpaceVerifier.verify(make(wcar,List.of(),wallPath),0,0,true,wcar,gate,List.of())),"side_wall_violation");
  for(int rear:new int[]{41900,41901}){var cc=car(v(42+rear,1000,2000,2000,4),0,rear-1000);var cp=List.of(new Point(0,-1000),new Point(0,1000),new Point(0,cc.z()));boolean ok=valid(()->FreeSpaceVerifier.verify(make(cc,List.of(),cp),0,0,true,cc,gate,List.of()));checkCase(ok==(rear==41900),"casing_edge_"+rear);}
  var almost=car(v(39,1000,2000,2999,4),0,26000);var almostPath=List.of(new Point(0,-1000),new Point(0,1000),new Point(0,26000));checkCase(valid(()->FreeSpaceVerifier.verify(make(almost,List.of(),almostPath),0,0,true,almost,gate,List.of())),"height_2999");
  var aboveDeck=car(v(38,1000,2000,4501,4),0,10000);var abovePath=List.of(new Point(0,-1000),new Point(0,1000),new Point(0,10000));
  checkCase(!valid(()->FreeSpaceVerifier.verify(make(aboveDeck,List.of(),abovePath),0,0,true,aboveDeck,gate,List.of())),"overall_height_4501");
  var low=car(v(8,1000,2000,3000,4),0,24100);var high=car(v(9,1000,2000,3001,4),0,24100);var high1=car(v(10,1000,2000,3001,4),0,24101);
  for(var c:List.of(low,high,high1)){var pp=List.of(new Point(0,-1000),new Point(0,1000),new Point(0,c.z()));boolean ok=valid(()->FreeSpaceVerifier.verify(make(c,List.of(),pp),0,0,true,c,gate,List.of()));checkCase(ok==(c!=high1),"height_"+c.v().id());}
  var orderGrid=new Grid(49600,ZonePlan.lanes("U",6600,49600,List.of(1500,1500),List.of(0d,2500d)),List.of());
  var longFirst=ZonePlan.car(orderGrid,v(90,1500,12000,1500,1),2500,23000,1);
  var blocker=ZonePlan.car(orderGrid,v(91,1500,16000,1500,1),0,29000,0);
  var orderGate=new FreeSpaceAccess.Gate(-5800,-3600,0);var occupancy=List.of(longFirst,blocker);
  var greedyOrder=FreeSpaceVoyage.planUnload(1,occupancy,orderGate,false,50,350,4000);
  var searchedOrder=FreeSpaceVoyage.planUnload(1,occupancy,orderGate,true,50,350,4000);
  checkCase(!greedyOrder.status().equals("VALID_ORDER") && searchedOrder.status().equals("VALID_ORDER") && searchedOrder.events().getFirst().vehicle().v().id()==blocker.v().id() && searchedOrder.remainingIds().isEmpty(),"same_stop_alternative_unload_order");
  checkCase(occupancy.size()==2 && occupancy.contains(blocker),"planning_does_not_remove_actual_vehicle");
  var lanes=ZonePlan.lanes("U",6600,49600,List.of(1595,1595),List.of(-2000d,2000d));var grid=new Grid(49600,lanes,List.of());var v1=v(11,1500,3595,1500,4);var v2=v(12,1500,3595,1500,4);
  var c1=ZonePlan.car(grid,v1,-2000,16000,0);var c1alt=ZonePlan.car(grid,v1,2000,16000,1);var c2=ZonePlan.car(grid,v2,-2000,16000,0);
  var fixture=new Fixture("BEAM",722,"test","LEGACY",V7Tests.route(List.of(v1,v2)),MultiStopPlanner.State.empty());var choices=Map.of(v1.id(),List.of(c1,c1alt),v2.id(),List.of(c2));
  var greedy=PartialPlacementSearch.search(fixture,grid,List.of(v1,v2),choices,1,100,100,2000,100000);var beam=PartialPlacementSearch.search(fixture,grid,List.of(v1,v2),choices,2,100,100,2000,100000);
  checkCase(!greedy.status().equals("VALID_PLAN")&&beam.status().equals("VALID_PLAN"),"partial_beam_recovers");
  var execution=new FreeSpaceVoyage.Execution(fixture,beam.schedule(),beam.replay());
  checkCase(!valid(()->execution.confirm(beam.replay().events().get(1)))&&execution.actual().isEmpty(),"event_order_cannot_skip");
  var forged=new FreeSpaceVoyage.Replay("altered",beam.replay().scheduleHash(),beam.replay().events(),"VALID_PLAN",0,0,0);
  checkCase(!valid(()->new FreeSpaceVoyage.Execution(fixture,beam.schedule(),forged)),"fixture_fingerprint_tamper");
  checkCase(execution.actual().isEmpty(),"unconfirmed_is_not_loaded");for(var event:beam.replay().events())execution.confirm(event);checkCase(execution.complete(),"confirmed_ledger");
  Files.write(Path.of(args[0]),rows);System.out.println("PASS V722 boundary assertions="+checks);
 }
}
