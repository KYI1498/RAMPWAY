package com.project.rampway.stowage.v74.voyage;

import com.project.rampway.stowage.v74.space.FreeSpaceAccess;
import com.project.rampway.stowage.v74.space.FreeSpaceVerifier;
import com.project.rampway.stowage.v74.space.ZoneReplay;

import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;
import com.project.rampway.stowage.v74.space.FreeSpaceAccess.Proof;
import static com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage.*;

/** A suffix starts with the confirmed occupancy AFTER discharges. No root replay. */
public final class IncrementalPlanner {
 static final FreeSpaceAccess.Gate G=FreeSpaceAccess.Gate.defaultGate();
 public record Candidate(Schedule schedule,List<Proof> proof,Leg leg,String source) {
  public Candidate {proof=List.copyOf(proof);}
 }
 final int stop;
 int alternatives,repairs,jointExpanded,complete,duplicates,repairExpanded,jointChecks,verified;
 long guardNs,verifyNs,repairNs;
 String failure="";
 final List<String> samples=new ArrayList<>(),comparisons=new ArrayList<>(),failures=new ArrayList<>();
 final boolean legacy=JointPlacementSearch.MODE==JointPlacementSearch.Mode.SINGLE_LEGACY;
 static String metrics(Candidate c){return c==null?",,":c.leg().ew()+","+c.leg().mx()+","+c.leg().mz();}
 final List<String> diagnostics=new ArrayList<>();
 void boundaryTrace(Grid g,Vehicle v,List<Car> cars,Car old){
  if(v.height()<=HeightZoneProfile.JOB.coveredMaxHeightMm)return;
  for(var lane:g.all())if(lane.width()>=v.width()){
   double z=Math.min(lane.limit(v.width()),HeightZoneProfile.JOB.heightBoundaryMm)-v.length()/2d;
   String status="GENERATED";
   try{
    var p=car(g,v,lane.x(),z,0);ZoneReplay.parked(p,g);
    if(old!=null&&p.x()==old.x()&&p.z()==old.z())status="EXISTING";
    for(var other:cars)if(other!=old&&LegPlanner.overlap(other.v(),v)&&ZoneReplay.gap(p,other)<600){status="BLOCKED_BY_"+other.v().id();break;}
   }catch(IllegalArgumentException err){status=err.getMessage();}
   diagnostics.add(stop+",BOUNDARY,"+v.id()+","+lane.x()+","+z+","+(z+v.length()/2d)+",,"+status);
  }
 }
 String heavy(Schedule s){
  var a=new ArrayList<String>();
  for(var c:s.frames().get(stop).cars())if(c.v().height()>3000)a.add(c.v().id()+"@"+c.x()+"/"+c.z());
  return String.join(";",a);
 }
 final Map<Long,Car> retained;
 final long deadline=System.nanoTime()+30_000_000_000L;
 int expanded,checks,attempts,edges;
 final Map<String,Integer> reasons=new TreeMap<>();
 public IncrementalPlanner(int stop,Map<Long,Car> actual){
  this(stop,actual,false);
 }
 public IncrementalPlanner(int stop,Map<Long,Car> actual,boolean allowConfirmedAtStop){
  this.stop=stop;retained=Map.copyOf(actual);
  check(actual.values().stream().allMatch(c->c.v().exit()>stop&&(allowConfirmedAtStop?c.v().board()<=stop:c.v().board()<stop)),"UNCONFIRMED_UNLOAD");
 }
 final List<String> audit=new ArrayList<>();
 void trace(Candidate old,Frame f,Leg l,String stage,String guard){
  double x=0,z=0;
  for(var c:f.cars()){x+=c.v().kg()*c.x()/1000;z+=c.v().kg()*(c.z()-28100)/1000;}
  var a=StabilityScore.sum(f.cars());
  var b=old==null?null:old.schedule().frames().get(stop);
  audit.add(stop+","+stage+","+guard.replace(',',';')+","+(old==null?"FIRST":StabilityScore.compare(l,old.leg()))+","+
    (b==null?",,,,":StabilityScore.pose(b)+","+old.leg().ew()+","+old.leg().mx()+","+old.leg().mz()+","+StabilityScore.key(old.leg()))+","+
    StabilityScore.pose(f)+","+Math.hypot(x/6.4,z/22.1)/175277+","+x+","+z+","+a.ew()+","+a.mx()+","+a.mz()+","+StabilityScore.key(a)+",1e-10,1e-6");
 }
 static Leg score(Frame f){return value(new Schedule(List.of(f))).legs().getFirst();}
 static Comparator<Leg> rank=StabilityScore.enabled?StabilityScore.order:Comparator.comparingDouble(Leg::ew).thenComparingDouble(x->Math.abs(x.mx())).thenComparingDouble(x->Math.abs(x.mz()));
 static Map<Long,Car> frame(Frame frame,int i,Collection<Vehicle> manifest){
  var expected=new TreeMap<Long,Car>();
  for(var c:frame.cars()){
   check(expected.put(c.v().id(),c)==null,"DUPLICATE");
   ZoneReplay.parked(c,frame.grid());
   for(var other:frame.cars())if(c!=other)check(ZoneReplay.gap(c,other)>=600,"CLEARANCE");
  }
  int count=0;for(var v:manifest)if(v.board()<=i&&i<v.exit()){
   check(expected.containsKey(v.id())&&expected.get(v.id()).v().equals(v),"MANIFEST");count++;
  }
  check(count==expected.size(),"EXTRA_ID");
  var list=frame.cars().stream().map(Car::v).toList();
  check(LoadingGroupPolicy.DEFAULT.allows(list),"GROUP_POLICY");
  check(list.stream().mapToDouble(Vehicle::kg).sum()<=175277,"WEIGHT_LIMIT");
  return expected;
 }
 public void verify(Schedule s,List<Proof> events,Collection<Vehicle> manifest){
  var live=new TreeMap<>(retained);int cursor=0;
  for(int i=stop;i<s.frames().size();i++){
   while(cursor<events.size()&&events.get(cursor).stop()==i){
    var e=events.get(cursor);var c=e.vehicle();var v=c.v();
    if(e.entering()){
     check(v.board()==i&&!live.containsKey(v.id()),"LOAD_ORDER");
     for(var a:live.values())check(a.v().exit()>i,"UNCONFIRMED_UNLOAD");
    }else check(v.exit()==i&&c.equals(live.get(v.id())),"UNLOAD_ORDER");
    FreeSpaceVerifier.verify(e,i,cursor++,e.entering(),c,G,live.values());
    if(e.entering())live.put(v.id(),c);else live.remove(v.id());
   }
   check(frame(s.frames().get(i),i,manifest).equals(live),"FIXED_CONFLICT");
  }
  check(live.isEmpty()&&cursor==events.size(),"TERMINAL");
 }
 void note(String key){reasons.merge(key,1,Integer::sum);}
 boolean limit(){
  if(System.nanoTime()>=deadline){note("TIME_LIMIT");return true;}
  if(expanded>=8000){note("PLACEMENT_SEARCH_EXHAUSTED");return true;}return false;
 }
 Candidate guard(Schedule s,Collection<Vehicle> manifest,String source){
  if(limit())return null;
  boolean seed=source.equals("REVALIDATED_WITNESS");
  if(!legacy&&!seed&&alternatives>=16){note("GUARD_LIMIT");failure="GUARD_LIMIT";return null;}
  if(!seed)alternatives++;
  if(source.startsWith("JOINT"))jointChecks++;
  if(source.startsWith("REPAIRED"))repairs++;
  long started=System.nanoTime();failure="";
  checks++;var live=new TreeMap<>(retained);var path=new ArrayList<Proof>();var b=new Budget(500,1500,30000);
  int i=stop;
  try{
   for(;i<s.frames().size();i++){
    var expected=frame(s.frames().get(i),i,manifest);
    for(boolean in:new boolean[]{false,true}){
     var due=new ArrayList<Car>();
     for(var c:(in?expected:live).values())if((in?c.v().board():c.v().exit())==i&&(!in||!live.containsKey(c.v().id())))due.add(c);
     if(!order(i,in,due,live,path,G,b,true)){
      var fail=lastFailure();
      note(b.attempts>=500?"ORDER_SEARCH_EXHAUSTED":fail!=null&&fail.reason().equals("SEARCH_BUDGET_EXHAUSTED")?"PATH_SEARCH_EXHAUSTED":in?"NO_PATH_FOUND_LOAD":"NO_PATH_FOUND_UNLOAD");
      failure="stop="+i+";"+(fail==null?"UNKNOWN":fail.toString())+(b.attempts>=500?";ORDER_SEARCH_EXHAUSTED":"");
      note(i>stop?"FUTURE_RESERVATION_CONFLICT":"CURRENT_PATH_FAILED");return null;
     }
    }
    check(live.equals(expected),"FIXED_CONFLICT");
   }
   long replayStart=System.nanoTime();verify(s,path,manifest);verifyNs+=System.nanoTime()-replayStart;verified++;
   if(System.nanoTime()>=deadline){note("TIME_LIMIT");failure="TIME_LIMIT";return null;}
   return new Candidate(s,path,score(s.frames().get(stop)),source);
  }catch(IllegalArgumentException ex){
   failure="stop="+i+";"+ex.getMessage();
   var f=s.frames().get(i);
   for(var c:f.cars()){
    try{ZoneReplay.parked(c,f.grid());}catch(IllegalArgumentException err){failure+=";id="+c.v().id();}
    for(var d:f.cars())if(c.v().id()<d.v().id()&&ZoneReplay.gap(c,d)<600)failure+=";ids="+c.v().id()+"/"+d.v().id();
   }
   note(ex.getMessage());if(i>stop)note("FUTURE_RESERVATION_CONFLICT");return null;}
  finally{if(!failure.isEmpty())failures.add(stop+","+source+","+failure.replace(',',';'));guardNs+=System.nanoTime()-started;attempts+=b.attempts;edges+=b.edges;}
 }
 static Schedule update(Schedule s,long id,Car next,int start){
  var frames=new ArrayList<>(s.frames());
  for(int i=start;i<frames.size();i++){
   var f=frames.get(i);var cs=new ArrayList<>(f.cars());cs.removeIf(c->c.v().id()==id);
   if(next!=null&&next.v().board()<=i&&i<next.v().exit())cs.add(next);
   frames.set(i,new Frame(f.grid(),cs));
  }return new Schedule(frames);
 }
 record Option(Schedule s,Leg leg){}
 List<Option> options(Schedule seed,Vehicle add,int at){
  var frame=seed.frames().get(at);var grid=frame.grid();var choices=new ArrayList<Option>();
  var cars=frame.cars();var before=at==stop?score(frame):null;
  var batch=add==null?cars.stream().filter(c->c.v().board()==at&&!retained.containsKey(c.v().id())).map(Car::v).toList():List.of(add);
  for(var v:batch){
   var old=cars.stream().filter(c->c.v().id()==v.id()).findFirst().orElse(null);
   double z=at!=stop?28100:(old==null?28100:old.z())-before.mz()*1000/v.kg();
   if(at==stop)boundaryTrace(grid,v,cars,old);
   for(var c:LegPlanner.choices(grid,v,cars,old,z)){
    if(limit())return choices;expanded++;
    var s=update(seed,v.id(),c,at);
    choices.add(new Option(s,at==stop?score(s.frames().get(stop)):null));
   }
  }
  // Vary an occupied lane's centre only when all its current users are unconfirmed.
  if(add==null&&at==stop&&grid.stern().isEmpty()&&seed.frames().subList(at,seed.frames().size()-1).stream().allMatch(x->x.grid().equals(grid))){
   for(var lane:grid.bow()){
    if(retained.values().stream().anyMatch(c->c.x()==lane.x()))continue;
    double mass=cars.stream().filter(c->c.x()==lane.x()).mapToDouble(c->c.v().kg()).sum();
    if(mass==0)continue;
    for(double dx:new double[]{-50,50,Math.rint(-before.mx()*2000/mass)/2}){
     if(dx==0||limit())continue;expanded++;
     try{
      var changed=new Grid(grid.cut(),grid.bow().stream().map(l->l!=lane?l:new Segment(l.id(),l.zone(),l.x()+dx,l.width(),l.start(),l.end())).toList(),List.of());
      var fs=new ArrayList<>(seed.frames());
      for(int k=at;k<fs.size()-1;k++){
       var next=new ArrayList<Car>();
       for(var c:fs.get(k).cars())next.add(c.x()!=lane.x()?c:car(changed,c.v(),c.x()+dx,c.z(),c.originalLane()));
       fs.set(k,new Frame(changed,next));
      }
      choices.add(new Option(new Schedule(fs),score(fs.get(at))));
     }catch(IllegalArgumentException reject){note("GRID_STATIC_REJECT");}
    }
   }
  }
  if(at==stop){
   var byRank=Comparator.comparing(Option::leg,rank);
   choices.sort(StabilityScore.enabled?byRank.thenComparing(o->StabilityScore.pose(o.s().frames().get(stop))):byRank);
  }
  return choices;
 }
 Candidate repair(Schedule s,Collection<Vehicle> manifest){
  for(int i=stop+1;i<s.frames().size()-1&&!limit();i++){
   if(!legacy&&(repairs>=2||alternatives>=16))return null;
   long clock=System.nanoTime();int previous=expanded;
   var variants=options(s,null,i);repairExpanded+=expanded-previous;repairNs+=System.nanoTime()-clock;
   for(var x:variants.subList(0,Math.min(16,variants.size()))){
    if(!legacy&&(repairs>=2||alternatives>=16))return null;
    var c=guard(x.s(),manifest,"REPAIRED_CONTINUATION");if(c!=null)return c;
   }
  }return null;
 }
 public Candidate plan(Schedule seed,Collection<Vehicle> manifest,Vehicle add){
  long start=System.nanoTime();int before=expanded,previous=checks,priorRepairs=repairs;
  int oldVerified=verified,oldComplete=complete,oldDup=duplicates,oldAttempts=attempts,oldEdges=edges;
  long oldRepair=repairNs;int oldExpanded=repairExpanded;
  long initialGuard=guardNs,initialVerify=verifyNs;
  var incumbent=single(seed,manifest,add);
  int singleExp=expanded-before,singleChecks=checks-previous;
  long singleNs=System.nanoTime()-start,singleGuard=guardNs-initialGuard;
  var mode=JointPlacementSearch.MODE;
  Candidate selected=incumbent;
  if(mode.name().startsWith("JOINT_2")||mode==JointPlacementSearch.Mode.JOINT_3){
   selected=new JointPlacementSearch(this,manifest,seed,add).improve(seed,incumbent,mode.name().startsWith("JOINT_2")?2:3);
  }
  check(incumbent==null||selected!=null&&(selected==incumbent||StabilityScore.compare(selected.leg(),incumbent.leg())<0),"RANK_REGRESSION");
  long elapsed=System.nanoTime()-start;
  comparisons.add(stop+","+(add==null?"RESERVED":"WALK_IN")+","+hash(new TreeMap<>(retained)) +","+hash(manifest)+","+seed.fingerprint()+","+
    metrics(incumbent)+","+metrics(selected)+","+(selected==null?"NO_VALID_WITNESS":selected.source())+","+singleExp+","+(expanded-before-singleExp)+
    ","+singleChecks+","+(checks-previous-singleChecks)+","+(repairs-priorRepairs)+","+elapsed/1e6+","+(guardNs-initialGuard)/1e6+","+(verifyNs-initialVerify)/1e6+
    ","+(complete-oldComplete)+","+(duplicates-oldDup)+","+alternatives+","+(repairExpanded-oldExpanded)+","+(repairNs-oldRepair)/1e6+
    ","+(verified-oldVerified)+","+(attempts-oldAttempts)+","+(edges-oldEdges)+","+(singleNs-singleGuard)/1e6+","+(elapsed-singleNs-(guardNs-initialGuard-singleGuard))/1e6+","+reasons.toString().replace(',', ';'));
  return selected;
 }
 Candidate single(Schedule seed,Collection<Vehicle> manifest,Vehicle add){
  Candidate incumbent=add==null?guard(seed,manifest,"REVALIDATED_WITNESS"):null;
  if(incumbent!=null)trace(null,seed.frames().get(stop),incumbent.leg(),"SEED","PASS");
  var variants=options(seed,add,stop);
  if(variants.isEmpty()&&incumbent==null)note("NO_STATIC_CANDIDATE_FOUND");
  int tried=0;
  var outcomes=new IdentityHashMap<Option,String>();
  for(var x:variants){
   if(limit()||tried>=16)break;
   if(incumbent!=null&&StabilityScore.compare(x.leg(),incumbent.leg())>=0){
    if(!StabilityScore.enabled)break;
    if(StabilityScore.compare(x.leg(),incumbent.leg())==0)trace(incumbent,x.s().frames().get(stop),x.leg(),"SINGLE_TIE_KEEP","NOT_RUN");
    continue;
   }
   tried++;
   var prior=new TreeMap<>(reasons);
   var c=guard(x.s(),manifest,add==null?"CURRENT_LEG":"WALK_IN");
   if(c==null&&tried==1&&reasons.containsKey("FUTURE_RESERVATION_CONFLICT"))c=repair(x.s(),manifest);
   outcomes.put(x,c!=null?"SELECTED_VALID":String.join(";",reasons.keySet().stream().filter(k->!Objects.equals(prior.get(k),reasons.get(k))).toList()));
   trace(incumbent,x.s().frames().get(stop),x.leg(),"SINGLE",c==null?failure:"PASS");
   if(c!=null){incumbent=c;if(!StabilityScore.enabled)break;}
  }
  if(incumbent==null&&!limit()){
   if(add==null)incumbent=repair(seed,manifest);
   else for(var v:variants.subList(0,Math.min(3,variants.size()))){
    incumbent=repair(v.s(),manifest);if(incumbent!=null)break;
   }
  }
  if(incumbent==null)note(limit()||tried>16||reasons.containsKey("PATH_SEARCH_EXHAUSTED")||reasons.containsKey("ORDER_SEARCH_EXHAUSTED")?"CONTINUATION_SEARCH_EXHAUSTED":"CONTINUATION_NOT_FOUND");
  for(var x:variants)if(!heavy(x.s()).isEmpty()){
   var outcome=outcomes.getOrDefault(x,incumbent!=null&&StabilityScore.compare(x.leg(),incumbent.leg())>=0?"NOT_BETTER":"NOT_CHECKED_BUDGET");
   diagnostics.add(stop+",OPTION,"+heavy(x.s())+",,,,"+x.leg().ew()+","+outcome);
  }
  return incumbent;
 }
}

