package com.project.rampway.stowage.v74;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.v74.ZonePlan.*;
import static com.project.rampway.stowage.v74.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;

/** Pre-boarding only. A booking has exactly one pose across its entire OD. */
public final class LegPlanner {
 public enum Policy { BASELINE, PER_LEG_EW_PROTECTED, PER_LEG_AXES_STRICT, TRADEOFF_DIAGNOSTIC }
 public record Bound(double minAbsMx,double minAbsMz,double maxMz,double ew){
  double target(){return Math.max(.03,ew);}
 }
 static double dist(double lo,double hi){return Math.max(0,Math.max(lo,-hi));}
 public static Bound lower(List<Vehicle> all,int i,List<Car> fixed){
  double xl=0,xh=0,zl=0,zh=0;
  for(var v:all)if(v.board()<=i&&i<v.exit()){
   double m=v.kg()/1000,x=5800-v.width()/2.,z=v.length()/2.;
   double a=-x,b=x,c=6600+z,d=(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?HeightZoneProfile.JOB.heightBoundaryMm:49600)-z;
   for(var p:fixed)if(p.v().id()==v.id()){a=b=p.x();c=d=p.z();break;}
   xl+=m*a;xh+=m*b;zl+=m*(c-28100);zh+=m*(d-28100);
  }
  double x=dist(xl,xh),z=dist(zl,zh);
  return new Bound(x,z,zh,Math.hypot(x/6.4,z/22.1)/175277);
 }
 public record Plan(Schedule schedule,FreeSpaceVoyage.Replay proof,Value metrics,String source){}
 public record Trace(String grid,int expanded,int complete,String status,int stop,String id,String action,int attempts,int edges,boolean ew,boolean strict){}
 final Fixture f;final List<Vehicle> all;final int n;final Bound[] lb;
 final EnumMap<Policy,Plan> best=new EnumMap<>(Policy.class);
 final List<Trace> traces=new ArrayList<>();
 final long deadline=System.nanoTime()+30_000_000_000L;
 final int width,budget;
 public LegPlanner(Fixture f,Schedule s,FreeSpaceVoyage.Replay proof,int width,int budget){
  check(f.initial().cars().isEmpty()&&width>0&&budget>0,"ROOT_ONLY");
  FreeSpaceVoyage.verifyReplay(f,s,proof);
  this.f=f;this.width=width;this.budget=budget;all=f.requests();n=f.visits().size()-1;
  lb=new Bound[n+1];for(int i=0;i<=n;i++)lb[i]=lower(all,i,List.of());
  var p=new Plan(s,proof,value(s),"V722");for(var k:Policy.values())best.put(k,p);
 }
 boolean protects(Value a,boolean strict){
  var ref=best.get(Policy.BASELINE).metrics();
  for(int i=0;i<n;i++){
   var x=a.legs().get(i);var y=ref.legs().get(i);
   if(x.ew()>y.ew()+EW_TOL||strict&&(Math.abs(x.mx())>Math.abs(y.mx())+AX_TOL||Math.abs(x.mz())>Math.abs(y.mz())+AX_TOL))return false;
  }return true;
 }
 long[] rank(Value a){
  long[] r=new long[n+6];double sx=0,sz=0;
  for(int i=0;i<n;i++){
   var l=a.legs().get(i);r[i]=Math.round(Math.max(0,l.ew()-lb[i].target())/EW_TOL);
   sx+=Math.abs(l.mx());sz+=Math.abs(l.mz());
  }
  Arrays.sort(r,0,n);var s=a.score();
  int i=n;for(double v:new double[]{s.peak(),s.mean(),s.mx()/6.4/175277,s.mz()/22.1/175277,sx/n/6.4/175277,sz/n/22.1/175277})r[i++]=Math.round(v/EW_TOL);
  return r;
 }
 int compare(long[] a,long[] b){
  for(int i=n-1;i>=0;i--)if(a[i]!=b[i])return Long.compare(a[i],b[i]);
  return Arrays.compare(a,b);
 }
 void evaluate(Schedule s,String source,int expanded){
  var gate=FreeSpaceAccess.Gate.defaultGate();
  var r=FreeSpaceVoyage.replay(f,s,gate,true,500,1500,30000);
  boolean ok=r.status().equals("VALID_PLAN"),ew=false,strict=false;
  String status=r.status(),id="",action="";int stop=-1;
  if(ok){
   FreeSpaceVoyage.verifyReplay(f,s,r);var a=value(s);ew=protects(a,false);strict=protects(a,true);
   if(!ew)status="PROTECTION_REJECT";
   for(var k:Policy.values())if(switch(k){case BASELINE->false;case PER_LEG_EW_PROTECTED->ew;case PER_LEG_AXES_STRICT->strict;case TRADEOFF_DIAGNOSTIC->true;})
    if(compare(rank(a),rank(best.get(k).metrics()))<0)best.put(k,new Plan(s,r,a,source));
  }else{
   var failure=FreeSpaceVoyage.lastFailure();
   if(failure!=null){stop=failure.stop();id=""+failure.id();action=failure.entering()?"LOAD":"UNLOAD";if(failure.reason().equals("SEARCH_BUDGET_EXHAUSTED"))status="PATH_SEARCH_EXHAUSTED";}
  }
  traces.add(new Trace(source,expanded,1,status,stop,id,action,r.eventAttempts(),r.pathEdges(),ew,strict));
 }
 static boolean overlap(Vehicle a,Vehicle b){return a.board()<b.exit()&&b.board()<a.exit();}
 static List<Car> choices(Grid g,Vehicle v,List<Car> cars,Car old,double target){
  var result=new LinkedHashSet<Car>();double h=v.length()/2.;
  for(var l:g.all())if(l.width()>=v.width()){
   double low=l.start()+h,high=Math.min(l.limit(v.width()),v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?HeightZoneProfile.JOB.heightBoundaryMm:49600)-h;
   var zs=new LinkedHashSet<Double>(List.of(high,low,28100.,Math.rint(target*2)/2));
   if(old!=null)for(int d:new int[]{0,150,-150,600,-600,1800,-1800})zs.add(old.z()+d);
   for(var c:cars)if(c!=old&&overlap(v,c.v())&&Math.abs(c.x()-l.x())<(v.width()+c.v().width())/2.+600){
    zs.add(c.hi()+600+h);zs.add(c.lo()-600-h);
   }
   next:for(double z:zs){
    if(z-h<6600||z+h>(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?HeightZoneProfile.JOB.heightBoundaryMm:49600)||old!=null&&old.x()==l.x()&&old.z()==z)continue;
    for(var c:cars)if(c!=old&&overlap(v,c.v())&&Math.abs(c.x()-l.x())<(v.width()+c.v().width())/2.+600&&Math.abs(c.z()-z)<(v.length()+c.v().length())/2.+600)continue next;
    try{var p=car(g,v,l.x(),z,g.all().indexOf(l));ZoneReplay.parked(p,g);result.add(p);}catch(IllegalArgumentException ignored){}
   }
  }
  // Later discharges may use central free intervals when the certified grid has a center lane.
  if(CentralSpaceCandidates.laterThanAnother(v,cars)) {
   for(var lane:g.all())if(lane.x()==0 && lane.width()>=v.width())
    for(double z:CentralSpaceCandidates.centers(v,cars))try {
     if(old!=null&&old.x()==0&&old.z()==z)continue;
     var p=car(g,v,0,z,g.all().indexOf(lane));
     boolean clear=true;
     for(var c:cars)if(c!=old&&overlap(v,c.v())&&ZoneReplay.gap(p,c)<600){clear=false;break;}
     if(clear){ZoneReplay.parked(p,g);result.add(p);}
    }catch(IllegalArgumentException ignored) { }
  }
  return List.copyOf(result);
 }
 record Draft(Schedule s,long[] score,int group){}
 Schedule replace(Schedule s,Car old,Car p){
  var frames=new ArrayList<>(s.frames());
  for(int i=p.v().board();i<p.v().exit();i++){
   var frame=frames.get(i);var cars=new ArrayList<>(frame.cars());
   cars.set(cars.indexOf(old),p);frames.set(i,new Frame(frame.grid(),cars));
  }return new Schedule(frames);
 }
 void refine(){
  var start=best.get(Policy.BASELINE);
  var beam=List.of(new Draft(start.schedule(),rank(start.metrics()),0));int expanded=0;
  var visited=new HashSet<Schedule>();visited.add(start.schedule());
  for(int depth=0;depth<4&&expanded<budget;depth++){
   var pool=new ArrayList<Draft>();
   outer:for(var b:beam){
    var cars=new ArrayList<>(bookings(b.s()));cars.sort(Comparator.comparingDouble((Car c)->-c.v().kg()*(c.v().exit()-c.v().board())));
    var metrics=value(b.s());
    for(var old:cars){
     var v=old.v();var g=b.s().frames().get(v.board()).grid();
     double target=old.z()-1000*metrics.legs().get(v.exit()-1).mz()/v.kg();
     for(var c:choices(g,v,cars,old,target)){
      if(++expanded>budget||expired("LOCAL"))break outer;
      try{for(int i=v.board();i<v.exit();i++)ZoneReplay.parked(c,b.s().frames().get(i).grid());}catch(IllegalArgumentException e){note("LOCAL",expanded,"INVALID_STATIC");continue;}
      var s=replace(b.s(),old,c);if(!visited.add(s))continue;
      var a=value(s);pool.add(new Draft(s,rank(a),protects(a,true)?0:protects(a,false)?1:2));
     }
    }
   }
   pool.sort((a,b)->compare(a.score(),b.score()));var next=new LinkedHashSet<Draft>();
   for(int group=0;group<3;group++){
    int count=0;
    for(var d:pool)if(d.group()==group){
     if(count++<2&&!expired("LOCAL"))evaluate(d.s(),"LOCAL_"+depth,Math.min(expanded,budget));
     next.add(d);if(count>=width/3)break;
    }
   }
   for(var d:pool)if(next.size()<width)next.add(d);
   beam=List.copyOf(next);if(beam.isEmpty())break;
  }
  note("LOCAL",Math.min(expanded,budget),expanded>=budget?"PLACEMENT_SEARCH_EXHAUSTED":"BEAM_END");
 }
 void note(String key,int count,String status){traces.add(new Trace(key,count,0,status,-1,"","",0,0,false,false));}
 boolean expired(String key){if(System.nanoTime()<deadline)return false;note(key,0,"TIME_LIMIT");return true;}

 static List<Segment> group(String name,double start,double end,int count,int w,double step){
  var centers=new ArrayList<Double>();for(int i=0;i<count;i++)centers.add((i-(count-1)/2.)*step);
  return lanes(name,start,end,Collections.nCopies(count,w),centers);
 }
 static Grid grid(int b,int s,int cut,int delta){
  // STERN_40 예약 차량 모델에는 폭 2,500mm 버스가 포함된다.
  // 2,500mm 차로와 600mm 차로 간격을 유지하면서 선체 폭 안에 배치한다.
  int bw=b==3?2500:2350,sw=s==5?1840:s==4?1900:2490;
  return new Grid(cut,group("B",6600,cut,b,bw,bw+600+delta),
   s==4?lanes("S",cut,49600,Collections.nCopies(4,sw),List.of(-4850.,-2350.,2350.,4850.)):group("S",cut,49600,s,sw,sw+600));
 }
 /** Fit the bow lanes to the widest actual vehicle; retain the certified stern lanes and clearances. */
 static Grid gridForVehicles(List<Vehicle> vehicles){
  int width=Math.max(2490,vehicles.stream().mapToInt(Vehicle::width).max().orElse(0));
  int count=Math.min(3,(11600+600)/(width+600));
  check(count>0,"VEHICLE_EXCEEDS_PARKING_WIDTH");
  Grid base=grid(3,4,24000,0);
  return new Grid(base.cut(),group("B",6600,base.cut(),count,width,width+600),base.stern());
 }
 record Partial(List<Car> cars,double key){}
 void construct(Grid g){
  String name=g.bow().size()+"/"+g.stern().size()+"@"+g.cut()+"_"+g.bow().getFirst().x();
  var order=new ArrayList<>(all);
  order.sort(Comparator.comparingDouble((Vehicle v)->-v.kg()*(v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm?100:1)).thenComparingInt(v->-v.exit()));
  var beam=List.of(new Partial(List.of(),0));int count=0;
  for(var v:order){
   if(expired(name))return;
   var pool=new ArrayList<Partial>();
   expand:for(var b:beam)for(var c:choices(g,v,b.cars(),null,28100)){
    if(++count>budget)break expand;
    var cars=new ArrayList<>(b.cars());cars.add(c);
    double risk=0,bound=0;
    for(var a:cars)for(var d:cars)if(a.z()<d.z()&&overlap(a.v(),d.v())&&Math.abs(a.x()-d.x())<(a.v().width()+d.v().width())/2.+600&&(a.v().exit()>d.v().exit()||a.v().board()<d.v().board()))risk++;
    for(int i=0;i<n;i++)bound=Math.max(bound,lower(all,i,cars).ew());
    pool.add(new Partial(cars,bound+risk*.1+Math.abs(c.z()-28100)*1e-8));
   }
   if(count>budget||pool.isEmpty()){note(name,Math.min(count,budget),count>budget?"PLACEMENT_SEARCH_EXHAUSTED":"NO_STATIC_CANDIDATE_FOUND");return;}
   pool.sort(Comparator.comparingDouble(Partial::key));
   var keep=new LinkedHashSet<Partial>();var seen=new HashSet<Double>();
   for(var b:pool)if(keep.size()<width&&seen.add(b.cars().getFirst().x()))keep.add(b);
   for(var b:pool)if(keep.size()<width)keep.add(b);
   beam=List.copyOf(keep);
   if(beam.getFirst().cars().size()==3){
    var c=beam.getFirst().cars().getLast();
    var blockers=beam.getFirst().cars().stream().filter(x->x!=c&&x.v().board()<c.v().board()&&x.v().exit()>c.v().board()).toList();
    var path=FreeSpaceAccess.plan(v.board(),0,true,c,FreeSpaceAccess.Gate.defaultGate(),blockers,1500,30000);
    if(path.proof()==null){note(name,count,"PARTIAL_"+path.status());var rotated=new ArrayList<>(beam);Collections.rotate(rotated,-1);beam=rotated;}
   }
  }
  for(var p:beam.subList(0,Math.min(2,beam.size())))evaluate(assemble(f,g,p.cars()),name,count);
 }

 // Extra symmetric-load stress search. Only the original pre-boarding schedule is an input.
 void permutations(){
  var base=best.get(Policy.PER_LEG_EW_PROTECTED).schedule();var g=base.frames().getFirst().grid();
  if(!g.stern().isEmpty()||!base.frames().subList(0,n).stream().allMatch(x->x.grid().equals(g)))return;
  var slots=new ArrayList<>(bookings(base));
  slots.sort(Comparator.comparingDouble(Car::z).reversed());
  var random=new Random(72102);
  var pool=new ArrayList<Draft>();
  for(int trial=0;trial<budget;trial++){
   if(expired("REPACK"))return;
   var vehicles=new ArrayList<>(slots.stream().map(Car::v).toList());
   for(int k=0;k<1+trial%13;k++){
    int i=random.nextInt(slots.size()),j=random.nextInt(slots.size());
    var a=vehicles.get(i);var b=vehicles.get(j);
    if(a.board()==0&&b.board()==0&&a.exit()==b.exit())Collections.swap(vehicles,i,j);
   }
   var packed=new ArrayList<Car>();
   try{
    for(int i=0;i<slots.size();i++){
     var old=slots.get(i);var v=vehicles.get(i);var l=old.occupied().getFirst();
     double end=l.limit(v.width());
     for(var p:packed)if(overlap(v,p.v())&&p.x()==old.x())end=Math.min(end,p.lo()-600);
     double z=v.board()==0?(v.exit()==n?end-v.length()/2.:Math.min(old.z(),end-v.length()/2.)):old.z();
     var c=car(g,v,old.x(),z,old.originalLane());ZoneReplay.parked(c,g);
     if(c.hi()>end)throw new IllegalArgumentException();
     packed.add(c);
    }
    var m=value(assemble(f,g,packed)).legs().get(n-1);
    double shift=Math.rint(-m.mx()*2000/m.kg())/2+(trial%5)*25;
    var grid=new Grid(g.cut(),lanes("U",6600,g.cut(),g.bow().stream().map(Segment::width).toList(),g.bow().stream().map(l->l.x()+shift).toList()),List.of());
    var shifted=packed.stream().map(c->car(grid,c.v(),c.x()+shift,c.z(),c.originalLane())).toList();
    var s=assemble(f,grid,shifted);var a=value(s);
    if(protects(a,false))pool.add(new Draft(s,rank(a),0));
   }catch(IllegalArgumentException invalid){continue;}
  }
  pool.sort((a,b)->compare(a.score(),b.score()));
  var seen=new HashSet<Schedule>();
  for(var d:pool)if(seen.add(d.s())){
   evaluate(d.s(),"REPACK",budget);if(seen.size()>=width)break;
  }
  note("REPACK",budget,"PLACEMENT_SEARCH_EXHAUSTED");
 }
 public Map<Policy,Plan> solve(){
  refine();if(f.name().equals("S2"))permutations();
  for(int[] config:new int[][]{{3,4,25100,0},{3,5,26300,200},{4,4,23000,50},{4,3,28100,0}}){
   if(expired("GRID"))break;
   construct(grid(config[0],config[1],config[2],config[3]));
  }
  return Map.copyOf(best);
 }
}

