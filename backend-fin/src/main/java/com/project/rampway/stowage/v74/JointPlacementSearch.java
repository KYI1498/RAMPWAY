package com.project.rampway.stowage.v74;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;
import static com.project.rampway.stowage.v74.FreeSpaceVoyage.*;

import static com.project.rampway.stowage.v74.IncrementalPlanner.*;

/** A branch is local to this departure. Only complete frames reach score() and guard(). */
final class JointPlacementSearch {
 enum Mode {SINGLE_LEGACY,SINGLE_MATCHED,JOINT_2,JOINT_3,SINGLE_STABLE,JOINT_2_STABLE,JOINT_2_RAW}
 static final Mode MODE=Mode.valueOf(System.getProperty("rampway.strategy","SINGLE_LEGACY"));
 static final int WIDTH=8, BRANCH=12;
 final IncrementalPlanner planner;
 final int stop;
 final Collection<Vehicle> manifest;
 final Vehicle extra;
 final List<Vehicle> current;
 final Map<Long,Car> original=new TreeMap<>();
 final Set<List<Car>> seen=new HashSet<>();
 final List<Full> pool=new ArrayList<>();
 final String seedHash;
 record Partial(List<Car> placed,double bound,String zone){}
 record Full(Frame frame,List<Car> group,Leg leg,Schedule anchor){}
 JointPlacementSearch(IncrementalPlanner p,Collection<Vehicle> all,Schedule seed,Vehicle extra){
  planner=p;stop=p.stop;manifest=List.copyOf(all);this.extra=extra;
  current=all.stream().filter(v->v.board()<=stop&&v.exit()>stop).sorted(Comparator.comparingLong(Vehicle::id)).toList();
  for(var c:seed.frames().get(stop).cars())original.put(c.v().id(),c);
  seedHash=seed.fingerprint();
 }
 static double priority(Car c){
  var v=c.v();return v.kg()*(1+Math.hypot(c.x()/6400,(c.z()-28100)/22100))+v.width()*v.length()/10000.;
 }
 List<List<Vehicle>> groups(Frame f,int size){
  var cars=f.cars().stream().filter(c->c.v().board()==stop&&!planner.retained.containsKey(c.v().id())&&(extra==null||extra.id()!=c.v().id()))
   .sorted(Comparator.comparingDouble(JointPlacementSearch::priority).reversed().thenComparingLong(c->c.v().id())).toList();
  var result=new ArrayList<List<Vehicle>>();
  for(int i=0;i<cars.size()&&i<6;i++){
   var lead=cars.get(i);var rest=cars.stream().filter(c->c!=lead).sorted(Comparator.comparingDouble((Car c)->
    -priority(c)*(c.x()==lead.x()?1.5:1)/(1+Math.abs(c.z()-lead.z())/43000.))).toList();
   for(int j=0;j<=Math.min(2,rest.size());j++){
    var g=new ArrayList<Vehicle>();if(extra!=null)g.add(extra);g.add(lead.v());
    for(int k=j;k<rest.size()&&g.size()<size;k++)g.add(rest.get(k).v());
    if(g.size()!=size)continue;
    g.sort(Comparator.comparingLong(Vehicle::id));
    if(!result.contains(g))result.add(g);
   }
  }
  return result.subList(0,Math.min(6,result.size()));
 }
 static boolean fits(Car c,List<Car> other){
  for(var a:other)if(ZoneReplay.gap(c,a)<600)return false;return true;
 }
 static List<Car> locations(Grid grid,Vehicle v,List<Car> fixed,List<Car> slots){
  double mx=0,mz=0;for(var c:fixed){mx+=c.x()*c.v().kg();mz+=(c.z()-28100)*c.v().kg();}
  if(StabilityScore.enabled){var l=StabilityScore.sum(fixed);mx=l.mx()*1000;mz=l.mz()*1000;}
  double target=28100-mz/v.kg(),targetX=-mx/v.kg();
  var all=new LinkedHashMap<String,Car>();
  // The old group locations include exchange and cyclic permutation anchors.
  for(var slot:slots)try{
   var c=car(grid,v,slot.x(),slot.z(),slot.originalLane());ZoneReplay.parked(c,grid);
   if(fits(c,fixed))all.put(c.x()+"/"+c.z(),c);
  }catch(IllegalArgumentException ignored){}
  var choices=new ArrayList<>(LegPlanner.choices(grid,v,fixed,null,target));
  choices.sort(Comparator.comparingDouble(c->Math.hypot((c.x()-targetX)/6400,(c.z()-target)/22100)));
  var lanes=new HashSet<Double>();
  for(var c:choices)if(lanes.add(c.x()))all.putIfAbsent(c.x()+"/"+c.z(),c);
  for(var c:choices)all.putIfAbsent(c.x()+"/"+c.z(),c);
  return all.values().stream().limit(BRANCH).toList();
 }
 static void requireNew(int stop,List<Vehicle> group){
  var ids=new HashSet<Long>();
  for(var v:group)check(v.board()==stop&&ids.add(v.id()),"NOT_CURRENT_NEW");
 }
 // In a two-car branch one vehicle remains free. Use canonical fixed moments.
 double partial(List<Car> placed){
  var l=StabilityScore.sum(placed);
  double xl=l.mx(),xh=xl,zl=l.mz(),zh=zl;
  for(var v:current)if(placed.stream().noneMatch(c->c.v().id()==v.id())){
   double m=v.kg()/1000,dx=m*(5800-v.width()/2.);
   xl-=dx;xh+=dx;zl+=m*(6600+v.length()/2.-28100);
   zh+=m*((v.height()>3000?HeightZoneProfile.JOB.heightBoundaryMm:49600)-v.length()/2.-28100);
  }
  return Math.hypot(LegPlanner.dist(xl,xh)/6.4,LegPlanner.dist(zl,zh)/22.1)/175277;
 }
 void search(Schedule anchor,List<Vehicle> order){
  requireNew(stop,order);
  var f=anchor.frames().get(stop);var g=f.grid();
  var slots=f.cars().stream().filter(c->order.contains(c.v())).toList();
  var kept=f.cars().stream().filter(c->!order.contains(c.v())).toList();
  var beam=List.of(new Partial(kept,0,""));
  for(int depth=0;depth<order.size();depth++){
   var v=order.get(depth);var next=new ArrayList<Partial>();
   for(var b:beam){
    for(var c:locations(g,v,b.placed(),slots)){
     if(planner.expanded>=7600||planner.limit()){planner.note("JOINT_GENERATION_LIMIT");return;}
     planner.expanded++;planner.jointExpanded++;
     var placed=new ArrayList<>(b.placed());placed.add(c);
     if(depth+1==order.size()){
      placed.sort(Comparator.comparingLong(x->x.v().id()));
      if(!seen.add(placed)){planner.duplicates++;continue;}
      var complete=new Frame(g,placed);
      try{frame(complete,stop,current);}catch(IllegalArgumentException invalid){planner.note(invalid.getMessage());continue;}
      for(var a:planner.retained.values())check(placed.contains(a),"FIXED_CONFLICT");
      var moved=placed.stream().filter(p->order.contains(p.v())&&!p.equals(original.get(p.v().id()))).toList();
      if(moved.size()<2)continue;
      var group=placed.stream().filter(p->order.contains(p.v())).toList();
      pool.add(new Full(complete,group,score(complete),anchor));planner.complete++;
     }else{
      // Unassigned CURRENT vehicles still contribute their entire relaxed moment interval.
      double bound=StabilityScore.enabled?partial(placed):LegPlanner.lower(current,stop,placed).ew();
      next.add(new Partial(placed,bound,c.x()+"/"+(c.z()<28100)));
     }
    }
   }
   next.sort(Comparator.comparingDouble(Partial::bound));
   var picked=new LinkedHashSet<Partial>();var zones=new HashSet<String>();
   for(var b:next)if(zones.add(b.zone())&&picked.size()<WIDTH)picked.add(b);
   for(var b:next)if(picked.size()<WIDTH)picked.add(b);
   beam=List.copyOf(picked);
  }
 }
 Schedule propagate(Full x){
  var s=x.anchor();
  for(var c:x.group())s=update(s,c.v().id(),c,stop);
  var fs=new ArrayList<>(s.frames());fs.set(stop,x.frame());return new Schedule(fs);
 }
 Candidate improve(Schedule seed,Candidate single,int max){
  var anchors=new ArrayList<Schedule>();if(single!=null)anchors.add(single.schedule());
  if(single==null||!single.schedule().equals(seed))anchors.add(seed);
  for(int k=0;k<6;k++)for(int size=2;size<=max;size++)for(var anchor:anchors){
   if(planner.expanded>=7600||planner.limit())break;
   var gs=groups(anchor.frames().get(stop),size);if(k>=gs.size())continue;
   var group=gs.get(k);
   search(anchor,group);search(anchor,group.reversed());
   if(size==3)search(anchor,List.of(group.get(1),group.get(2),group.get(0)));
  }
  var sort=Comparator.comparing(Full::leg,rank);
  pool.sort(StabilityScore.enabled?sort.thenComparing(x->StabilityScore.pose(x.frame())):sort);
  Candidate best=single;
  var sampled=new HashMap<Integer,Integer>();
  for(var x:pool){
   if(planner.limit())break;
   int size=x.group().size();String outcome;
   if(best!=null&&StabilityScore.compare(x.leg(),best.leg())>=0){
    outcome="NOT_BETTER";
    if(StabilityScore.compare(x.leg(),best.leg())==0)planner.trace(best,x.frame(),x.leg(),"JOINT_TIE_KEEP","NOT_RUN");
   }
   else if(planner.alternatives>=16){outcome="GUARD_LIMIT";planner.note("GUARD_LIMIT");}
   else{
    var trial=propagate(x);
    var result=planner.guard(trial,manifest,"JOINT_"+size);
    outcome=planner.failure;
    planner.trace(best,x.frame(),x.leg(),"JOINT",result==null?outcome:"PASS");
    if(result!=null){best=result;outcome="SELECTED_VERIFIED";}
   }
   // Record every guard attempt plus representative untested candidates of each size.
   if((outcome.equals("NOT_BETTER")||outcome.equals("GUARD_LIMIT"))&&sampled.merge(size,1,Integer::sum)>3)continue;
   var positions=new ArrayList<String>();var ids=new ArrayList<String>();var moved=new ArrayList<String>();
   for(var c:x.group()){ids.add(""+c.v().id());positions.add(c.v().id()+"@"+c.x()+"/"+c.z());}
   for(var c:x.frame().cars())if(!c.equals(original.get(c.v().id())))moved.add(""+c.v().id());
   planner.samples.add(String.join(",",String.valueOf(stop),String.valueOf(size),String.join(";",ids),String.join(";",positions),
    String.join(";",moved),seedHash,hash(x.frame()),"PASS",""+x.leg().ew(),""+x.leg().mx(),""+x.leg().mz(),outcome.replace(',',';')));
  }
  return best;
 }
}
