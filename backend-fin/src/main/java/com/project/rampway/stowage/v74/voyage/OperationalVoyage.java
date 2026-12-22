package com.project.rampway.stowage.v74.voyage;

import com.project.rampway.stowage.v74.space.FreeSpaceAccess;
import com.project.rampway.stowage.v74.space.FreeSpaceVerifier;

import com.project.rampway.stowage.v74.geometry.HeightZoneProfile;
import com.project.rampway.stowage.v74.model.LoadingGroupPolicy;
import com.project.rampway.stowage.v74.model.BoardingQueueSnapshot;
import java.util.*;
import java.nio.file.*;
import java.io.*;
import java.time.Clock;
import java.time.Instant;
import static com.project.rampway.stowage.v74.space.ZonePlan.*;
import static com.project.rampway.stowage.v74.space.ReservationWitness.*;
import com.project.rampway.stowage.v74.StowageEngine.Vehicle;
import com.google.gson.*;
import com.project.rampway.stowage.v74.space.FreeSpaceAccess.Proof;
import static com.project.rampway.stowage.v74.voyage.FreeSpaceVoyage.*;

import static com.project.rampway.stowage.v74.voyage.IncrementalPlanner.*;
/** Single voyage. Only confirmation of the next signed-off path changes occupancy. */
public final class OperationalVoyage {
 public record Ticket(String eventId,int stop,long revision,int sequence,String action,String vehicleId,String proofHash){}
 public record Decision(int stop,String vehicleId,String status,List<String> reasons,Vehicle request,double remainingKg,double remainingM2,String guard,String before,String after){}
 public record Snapshot(int stop,long revision,String parent,String digest,Frame actual,Frame planned,String witness,String source,String phase,List<Vehicle> manifest,List<Decision> decisions){}
 final Fixture original;
 private final TreeMap<Long,Car> actual=new TreeMap<>();
 private final LinkedHashMap<Long,Vehicle> accepted=new LinkedHashMap<>();
 private final List<Proof> issued=new ArrayList<>();
 private final List<Candidate> guards=new ArrayList<>();
 public synchronized List<Proof> issued(){return List.copyOf(issued);}
 public synchronized List<Candidate> witnesses(){return List.copyOf(guards);}
 private final List<Proof> ledger=new ArrayList<>();
 private final List<Ticket> tickets=new ArrayList<>();
 private final List<Snapshot> history=new ArrayList<>();
 private final List<Decision> decisions=new ArrayList<>();
 private List<Proof> queue=List.of();
 private int unloadAttempts,unloadEdges;
 private int cursor,stop=-1;
 private long revision;
 private String phase="CLOSED";
 private Schedule witness;
 private Candidate draft;
 private IncrementalPlanner solver;
 // V7.4 state is kept separately from the V7.3.3 DTO contract.
 public record RevisionEvent(String commandId,String actor,String reason,String action,long vehicleId,
   String status,String previousPlanRef,String newPlanRef,long planRevision,long queueVersion,long stateRevision,String at){}
 public record RevisionResult(String commandId,String status,String detail,long planRevision,long queueVersion,long stateRevision){}
 public record IssuedRevision(String issueRef,String previousRef,long planRevision,long queueVersion,Schedule schedule,List<Proof> queue) {
  public IssuedRevision{queue=List.copyOf(queue);}
 }
 public record QueueV74(String schemaVersion,String algorithmVersion,String voyageId,String voyageStopId,int visitOrder,String phase,String readiness,
   String issuedPlanRef,String previousPlanRef,String supersededIssueRef,long planRevision,long queueVersion,long stateRevision,
   String profileId,String geometryFingerprint,String manifestFingerprint,int confirmedBeforeRevisionCount,
   int retainedFromEarlierStops,int totalInCurrentRevision,int confirmedInRevision,int remainingInRevision,
   int totalConfirmedBoardedAtStop,List<BoardingQueueSnapshot.Item> boardingQueue,String nextVehicleId,
   Integer nextLoadingOrder,Ticket nextTicket,List<Long> excludedVehicleIds,String changeReason,String changedBy,String reissuedAt){}
 private record PendingRevision(String commandId,String actor,String reason,String action,long id,
   LinkedHashMap<Long,Vehicle> manifest,Candidate candidate,IncrementalPlanner planner,String oldRef){}
 private record StoredCommand(String fingerprint,RevisionResult result){}
 private final Map<String,StoredCommand> commands74=new HashMap<>();
 private final Map<String,StoredCommand> confirmations74=new HashMap<>(),approvals74=new HashMap<>();
 private final List<RevisionEvent> revisionEvents=new ArrayList<>();
 private final List<IssuedRevision> issuedHistory74=new ArrayList<>();
 private final List<Long> excluded74=new ArrayList<>();
 private Clock revisionClock=Clock.systemUTC();
 private long planRevision74,queueVersion74;
 private int confirmedBefore74;
 private String previousRef74,reason74,actor74,reissuedAt74,uncertainVehicle74;
 private String manifestFingerprint74;
 private PendingRevision pending74;
 public synchronized void useRevisionClock(Clock clock){revisionClock=Objects.requireNonNull(clock);}
 public synchronized List<RevisionEvent> revisionEvents(){return List.copyOf(revisionEvents);}
 public synchronized List<IssuedRevision> issuedHistory74(){return List.copyOf(issuedHistory74);}
 public synchronized long planRevision(){return planRevision74;}
 public synchronized long stateRevision(){return revision;}
 public synchronized long queueVersion(){return queueVersion74;}
 public synchronized Frame currentPlan74(){return witness.frames().get(stop);}
 private String now74(){return Instant.now(revisionClock).toString();}
 private RevisionResult result74(String id,String status,String detail){return new RevisionResult(id,status,detail,planRevision74,queueVersion74,revision);}
 private RevisionResult remember74(String id,String fingerprint,RevisionResult result){commands74.put(id,new StoredCommand(fingerprint,result));return result;}
 private void audit74(String id,String actor,String why,String action,long vehicle,String status,String oldRef,String newRef){
  revisionEvents.add(new RevisionEvent(id,actor,why,action,vehicle,status,oldRef,newRef,planRevision74,queueVersion74,revision,now74()));
 }
 /** Record a real call/entry; querying next() never changes physical or call state. */
 public synchronized Ticket markCalled74(Ticket ticket){
  check(uncertainVehicle74==null&&next().equals(ticket)&&ticket.action().equals("LOAD"),"CALL_CONFLICT");
  uncertainVehicle74=ticket.vehicleId();revision++;return next();
 }
 /** Only a verified field reconciliation can clear an outstanding call. */
 public synchronized void reconcileNotEntered74(String vehicleId,String actor,String reason){
  check(Objects.equals(uncertainVehicle74,vehicleId)&&actor!=null&&!actor.isBlank()&&reason!=null&&!reason.isBlank(),"RECONCILIATION_REQUIRED");
  uncertainVehicle74=null;revision++;audit74("",actor,reason,"RECONCILE",Long.parseLong(vehicleId),"NOT_ENTERED",issuedRef,null);
 }
 public synchronized void resumeAfterHold74(String actor,String reason){
  check(phase.equals("HOLD_MANUAL_REVIEW")&&uncertainVehicle74==null&&pending74==null&&actor!=null&&!actor.isBlank()&&reason!=null&&!reason.isBlank(),"RECONCILIATION_REQUIRED");
  var simulated=new TreeMap<>(actual);
  for(int i=cursor;i<queue.size();i++){
   var p=queue.get(i);FreeSpaceVerifier.verify(p,stop,ledger.size()+i-cursor,p.entering(),p.vehicle(),G,simulated.values());
   if(p.entering())simulated.put(p.vehicle().v().id(),p.vehicle());else simulated.remove(p.vehicle().v().id());
  }
  check(frame(witness.frames().get(stop),stop,accepted.values()).equals(simulated),"RESUME_FRAME");
  var verifier=new IncrementalPlanner(stop,actual,true);
  check(verifier.guard(witness,accepted.values(),"REVALIDATED_WITNESS")!=null,"RESUME_PATH_UNPROVEN");
  phase="BOARDING";revision++;audit74("",actor,reason,"RESUME",0,"RESUMED",issuedRef,issuedRef);
 }
 /** Stage a revision. Until approval the old queue remains disabled and actual occupancy is untouched. */
 public synchronized RevisionResult prepareRevision74(String commandId,String actor,String reason,String action,long id,
   Vehicle replacement,long expectedPlanRevision,long expectedStateRevision){
  check(commandId!=null&&!commandId.isBlank()&&actor!=null&&!actor.isBlank()&&reason!=null&&!reason.isBlank(),"INVALID_COMMAND");
  String fingerprint=hash(action+"/"+id+"/"+replacement+"/"+actor+"/"+reason+"/"+expectedPlanRevision+"/"+expectedStateRevision);
  var stored=commands74.get(commandId);
  if(stored!=null){check(stored.fingerprint().equals(fingerprint),"COMMAND_ID_MISMATCH");return stored.result();}
  check(expectedPlanRevision==planRevision74&&expectedStateRevision==revision,"STALE_REVISION");
  check(phase.equals("BOARDING")&&issuedRef!=null&&pending74==null,"REVISION_NOT_ALLOWED");
  check(Set.of("EXCLUDE","ADD","MEASURE").contains(action),"INVALID_ACTION");
  var old=accepted.get(id);
  if(action.equals("MEASURE")&&old!=null&&actual.containsKey(id)){
   phase="HOLD_MANUAL_REVIEW";revision++;audit74(commandId,actor,reason,action,id,"CONFIRMED_MEASUREMENT_REVIEW",issuedRef,null);
   return remember74(commandId,fingerprint,result74(commandId,"CONFIRMED_MEASUREMENT_REVIEW","FIXED_WEIGHT"));
  }
  if(action.equals("ADD"))check(old==null&&replacement!=null&&replacement.id()==id&&replacement.board()==stop&&replacement.exit()>stop&&replacement.exit()<original.visits().size(),"INVALID_WALK_IN");
  else check(old!=null&&old.board()==stop&&!actual.containsKey(id),"CONFIRMED_OR_INVALID_VEHICLE");
  if(action.equals("MEASURE"))check(replacement!=null&&replacement.id()==id&&replacement.board()==old.board()&&replacement.exit()==old.exit()&&replacement.type()==old.type()&&replacement.priority()==old.priority()&&replacement.length()==old.length()&&replacement.width()==old.width()&&replacement.height()==old.height()&&Double.isFinite(replacement.kg())&&replacement.kg()>0,"INVALID_MEASUREMENT");
  phase="HOLD_MANUAL_REVIEW";revision++;
  if(uncertainVehicle74!=null){audit74(commandId,actor,reason,action,id,"RECONCILIATION_REQUIRED",issuedRef,null);return remember74(commandId,fingerprint,result74(commandId,"RECONCILIATION_REQUIRED",uncertainVehicle74));}
  if(action.equals("ADD")||action.equals("MEASURE")){
   var current=witness.frames().get(stop).cars().stream().map(Car::v).filter(v->v.id()!=id).toList();
   double kg=175277-current.stream().mapToDouble(Vehicle::kg).sum();
   double area=477.24-current.stream().mapToDouble(v->v.width()*(double)v.length()/1e6).sum();
   var violations=screen(replacement,current,kg,area);
   if(!violations.isEmpty()){
    audit74(commandId,actor,reason,action,id,"REJECTED_CONSTRAINT",issuedRef,null);
    return remember74(commandId,fingerprint,result74(commandId,"REJECTED_CONSTRAINT",violations.toString()));
   }
  }
  var manifest=new LinkedHashMap<>(accepted);var seed=witness;Vehicle add=null;
  if(action.equals("EXCLUDE")){manifest.remove(id);seed=update(seed,id,null,stop);}
  if(action.equals("ADD")){manifest.put(id,replacement);add=replacement;}
  if(action.equals("MEASURE")){
   manifest.put(id,replacement);var oldCar=witness.frames().get(stop).cars().stream().filter(c->c.v().id()==id).findFirst().orElseThrow();
   seed=update(seed,id,car(witness.frames().get(stop).grid(),replacement,oldCar.x(),oldCar.z(),oldCar.originalLane()),stop);
  }
  phase="REPLANNING";
  var planner=new IncrementalPlanner(stop,actual,true);
  Candidate candidate;
  try { candidate=planner.plan(seed,manifest.values(),add); }
  catch(RuntimeException failure){candidate=null;planner.reasons.merge("PLANNER_ERROR",1,Integer::sum);}
  if(candidate==null){phase="HOLD_MANUAL_REVIEW";audit74(commandId,actor,reason,action,id,"NO_VALID_PLAN_FOUND",issuedRef,null);return remember74(commandId,fingerprint,result74(commandId,"NO_VALID_PLAN_FOUND",planner.reasons.toString()));}
  try{planner.verify(candidate.schedule(),candidate.proof(),manifest.values());}
  catch(RuntimeException failure){phase="HOLD_MANUAL_REVIEW";audit74(commandId,actor,reason,action,id,"VERIFICATION_FAILED",issuedRef,null);return remember74(commandId,fingerprint,result74(commandId,"VERIFICATION_FAILED",failure.toString()));}
  pending74=new PendingRevision(commandId,actor,reason,action,id,manifest,candidate,planner,issuedRef);phase="DRAFT";
  audit74(commandId,actor,reason,action,id,"DRAFT",issuedRef,null);
  return remember74(commandId,fingerprint,result74(commandId,"DRAFT","APPROVAL_REQUIRED"));
 }
 /** Publish only after a full independent path replay, with queue and plan changed atomically. */
 public synchronized RevisionResult approveRevision74(String commandId,String actor,long expectedStateRevision){
  String fingerprint=hash(commandId+"/"+actor+"/"+expectedStateRevision);
  var prior=approvals74.get(commandId);
  if(prior!=null){check(prior.fingerprint().equals(fingerprint),"COMMAND_ID_MISMATCH");return prior.result();}
  check(pending74!=null&&phase.equals("DRAFT")&&pending74.commandId().equals(commandId),"NO_DRAFT");
  check(actor!=null&&!actor.isBlank()&&expectedStateRevision==revision&&uncertainVehicle74==null,"STALE_REVISION");
  var p=pending74;p.planner().verify(p.candidate().schedule(),p.candidate().proof(),p.manifest().values());
  // Construct and check every current-leg proof before mutating committed state.
  var simulated=new TreeMap<>(actual);var fresh=new ArrayList<Proof>();
  for(var proof:p.candidate().proof())if(proof.stop()==stop){
   check(proof.entering()&&!simulated.containsKey(proof.vehicle().v().id()),"REVISION_QUEUE");
   var q=FreeSpaceAccess.proof(stop,ledger.size()+fresh.size(),true,proof.vehicle(),G,simulated.values(),proof.waypoints());
   FreeSpaceVerifier.verify(q,stop,q.sequence(),true,q.vehicle(),G,simulated.values());fresh.add(q);simulated.put(q.vehicle().v().id(),q.vehicle());
  }
  check(frame(p.candidate().schedule().frames().get(stop),stop,p.manifest().values()).equals(simulated),"REVISION_FRAME");
  previousRef74=p.oldRef();confirmedBefore74=(int)ledger.stream().filter(e->e.stop()==stop&&e.entering()).count();
  accepted.clear();accepted.putAll(p.manifest());witness=p.candidate().schedule();draft=p.candidate();solver=p.planner();
  queue=List.copyOf(fresh);cursor=0;issued.addAll(fresh);guards.add(draft);revision++;planRevision74++;queueVersion74++;
  issueRevision=revision;issueManifest=effective().fingerprint();issuedRef=hash(stateHash()+"/"+issueManifest+"/"+planHash()+"/"+queue+"/"+queueVersion74);
  manifestFingerprint74=hash(HeightZoneProfile.JOB.bind(issueManifest+"/"+new TreeMap<>(actual)));
  unloadCount=(int)ledger.stream().filter(e->e.stop()==stop&&!e.entering()).count();
  if(p.action().equals("EXCLUDE"))excluded74.add(p.id());reason74=p.reason();actor74=p.actor();reissuedAt74=now74();
  phase=queue.isEmpty()?"READY_TO_DEPART":"BOARDING";pending74=null;
  issuedHistory74.add(new IssuedRevision(issuedRef,previousRef74,planRevision74,queueVersion74,witness,queue));
  audit74(commandId,actor,p.reason(),p.action(),p.id(),"ISSUED",previousRef74,issuedRef);
  var result=result74(commandId,"ISSUED",issuedRef);approvals74.put(commandId,new StoredCommand(fingerprint,result));return result;
 }
 /** Confirmation retries are idempotent only for the same command and exact ticket. */
 public synchronized RevisionResult confirm74(String commandId,String actor,Ticket ticket,long expectedPlanRevision,long expectedQueueVersion,long expectedStateRevision){
  check(commandId!=null&&!commandId.isBlank()&&actor!=null&&!actor.isBlank()&&ticket!=null,"INVALID_COMMAND");
  String fingerprint=hash(actor+"/"+ticket+"/"+expectedPlanRevision+"/"+expectedQueueVersion+"/"+expectedStateRevision);
  var prior=confirmations74.get(commandId);
  if(prior!=null){check(prior.fingerprint().equals(fingerprint),"COMMAND_ID_MISMATCH");return prior.result();}
  check(expectedPlanRevision==planRevision74&&expectedQueueVersion==queueVersion74&&expectedStateRevision==revision,"STALE_ISSUE");
  confirm(ticket);var result=result74(commandId,"CONFIRMED",ticket.eventId());
  confirmations74.put(commandId,new StoredCommand(fingerprint,result));
  audit74(commandId,actor,"physical confirmation",ticket.action(),Long.parseLong(ticket.vehicleId()),"CONFIRMED",issuedRef,issuedRef);return result;
 }
 public synchronized QueueV74 boardingQueueV74(){
  var old=boardingQueueSnapshot();int totalConfirmed=(int)ledger.stream().filter(e->e.stop()==stop&&e.entering()).count();
  int retained=(int)actual.values().stream().filter(c->c.v().board()<stop).count();
  boolean callable=uncertainVehicle74==null&&old.readiness().equals("CALLABLE");
  return new QueueV74("1.1","V7.4",null,null,stop,phase,callable?"CALLABLE":"DISABLED",issuedRef,previousRef74,previousRef74,planRevision74,queueVersion74,revision,
   HeightZoneProfile.JOB.name(),HeightZoneProfile.JOB.geometryFingerprint,manifestFingerprint74==null?old.manifestFingerprint():manifestFingerprint74,confirmedBefore74,retained,
   old.totalToBoard(),old.confirmedBoardedCount(),old.pendingBoardingCount(),totalConfirmed,old.boardingQueue(),callable?old.nextVehicleId():null,callable?old.nextLoadingOrder():null,callable?old.nextTicket():null,
   List.copyOf(excluded74),reason74,actor74,reissuedAt74);
 }
 public OperationalVoyage(Fixture f,LegPlanner.Plan baseline){
  original=f;for(var v:f.requests())accepted.put(v.id(),v);
  verifyReplay(f,baseline.schedule(),baseline.proof());witness=baseline.schedule();
 }
 public synchronized Map<Long,Car> onboard(){return Map.copyOf(actual);}
 public synchronized List<Proof> ledger(){return List.copyOf(ledger);}
 public synchronized List<Ticket> confirmations(){return List.copyOf(tickets);}
 public synchronized List<Snapshot> snapshots(){return List.copyOf(history);}
 public synchronized List<Decision> decisions(){return List.copyOf(decisions);}
 public synchronized String phase(){return phase;}
 public synchronized String stateHash(){return hash(HeightZoneProfile.JOB.bind(""+stop)+"/"+revision+"/"+phase+"/"+actual+"/"+accepted+"/"+ledger);}
 public synchronized String planHash(){return witness.fingerprint();}
 public synchronized List<String> diagnostics(){return List.copyOf(solver.diagnostics);}
 synchronized List<String> jointRows(){return List.copyOf(solver.samples);}
 synchronized List<String> failures(){return List.copyOf(solver.failures);}
 synchronized List<String> comparisons(){return List.copyOf(solver.comparisons);}
 public synchronized String stats(){return unloadAttempts+"/"+unloadEdges+"/"+solver.expanded+"/"+solver.checks+"/"+solver.attempts+"/"+solver.edges+"/"+solver.reasons.toString().replace(',',';');}
 void hold(String why){phase="HOLD_MANUAL_REVIEW";throw new IllegalStateException(why);}
 void prepare(List<Proof> proof){
  var temp=new TreeMap<>(actual);var q=new ArrayList<Proof>();
  for(var p:proof)if(p.stop()==stop){
   var next=FreeSpaceAccess.proof(stop,ledger.size()+q.size(),p.entering(),p.vehicle(),G,temp.values(),p.waypoints());
   FreeSpaceVerifier.verify(next,stop,next.sequence(),p.entering(),p.vehicle(),G,temp.values());q.add(next);
   if(p.entering())temp.put(p.vehicle().v().id(),p.vehicle());else temp.remove(p.vehicle().v().id());
  }
  issued.addAll(q);queue=List.copyOf(q);cursor=0;
 }
 public synchronized void arrive(){
  check(phase.equals("CLOSED")||phase.equals("DEPARTED"),"PHASE");
  issuedRef=null;issueRevision=null;issueManifest=null;stop++;revision++;phase="UNLOADING";draft=null;
  var off=planUnload(stop,actual.values(),G,true,500,1500,30000);
  unloadAttempts=off.attempts();unloadEdges=off.pathEdges();
  if(!off.status().equals("VALID_ORDER"))hold(off.status());
  prepare(off.events());if(queue.isEmpty())phase="BOARDING";
 }
 public synchronized Ticket next(){
  check(cursor<queue.size()&&(phase.equals("UNLOADING")||phase.equals("BOARDING")),"NO_PENDING_EVENT");
  var p=queue.get(cursor);return new Ticket(original.fingerprint()+"/"+p.digest()+"/"+revision+"/"+p.sequence(),stop,revision,p.sequence(),p.entering()?"LOAD":"UNLOAD",""+p.vehicle().v().id(),p.digest());
 }
 public synchronized void confirm(Ticket t){
  check(!tickets.contains(t),"DUPLICATE_EVENT");check(t.revision()==revision,"STALE_REVISION");
  check(next().equals(t),"EVENT_MISMATCH");var p=queue.get(cursor);var c=p.vehicle();var v=c.v();
  check(v.equals(accepted.get(v.id())),"MANIFEST");
  if(p.entering())check(v.board()==stop&&!actual.containsKey(v.id())&&actual.values().stream().noneMatch(a->a.v().exit()<=stop),"UNCONFIRMED_UNLOAD");
  else check(c.equals(actual.get(v.id()))&&v.exit()==stop,"UNLOAD_MISMATCH");
  FreeSpaceVerifier.verify(p,stop,ledger.size(),p.entering(),c,G,actual.values());
  if(p.entering())actual.put(v.id(),c);else actual.remove(v.id());
  if(p.entering()&&Objects.equals(uncertainVehicle74,t.vehicleId()))uncertainVehicle74=null;
  tickets.add(t);ledger.add(p);revision++;cursor++;
  if(cursor==queue.size())phase=p.entering()?"READY_TO_DEPART":"BOARDING";
 }
 public synchronized boolean pending(){return cursor<queue.size();}
 void editable(){
  if(phase.equals("UNLOADING"))hold("UNCONFIRMED_UNLOAD");
  check(phase.equals("BOARDING")&&draft==null,"FIXED_CONFLICT");
 }
 public synchronized void unavailable(long id,String why){
  check(!actual.containsKey(id),"FIXED_CONFLICT");editable();
  var v=accepted.get(id);check(v!=null&&v.board()==stop&&Set.of("NO_SHOW","BOARDING_UNAVAILABLE").contains(why),"INVALID_REQUEST");
  var prior=planHash();accepted.remove(id);witness=update(witness,id,null,stop);revision++;
  decisions.add(new Decision(stop,""+id,why,List.of(why),v,remaining(),space(),"RECHECK_REQUIRED",prior,planHash()));
 }
 double remaining(){return 175277-score(witness.frames().get(stop)).kg();}
 double space(){return 477.24-witness.frames().get(stop).cars().stream().mapToDouble(c->c.v().width()*c.v().length()/1e6).sum();}
 /** New input revision before permitting boarding. Keep old immutable snapshots. */
 public synchronized void measured(Vehicle v){
  editable();var was=accepted.get(v.id());
  check(was!=null&&was.board()==stop&&v.board()==stop&&v.exit()==was.exit()&&was.type()==v.type()&&was.priority()==v.priority(),"MEASUREMENT_OD");
  var fr=witness.frames().get(stop);
  var old=fr.cars().stream().filter(c->c.v().id()==v.id()).findFirst().orElseThrow();
  var manifest=new LinkedHashMap<>(accepted);manifest.put(v.id(),v);
  var planner=new IncrementalPlanner(stop,actual);
  Candidate trial;
  try{
   var pos=car(fr.grid(),v,old.x(),old.z(),old.originalLane());
   trial=planner.plan(update(witness,v.id(),pos,stop),manifest.values(),null);
  }catch(IllegalArgumentException invalid){trial=null;}
  if(trial==null)trial=planner.plan(update(witness,v.id(),null,stop),manifest.values(),v);
  if(trial==null)hold("MEASUREMENT_NOT_VERIFIED");
  var before=planHash();witness=trial.schedule();accepted.put(v.id(),v);revision++;
  decisions.add(new Decision(stop,""+v.id(),"REMEASURED",List.of(),v,remaining(),space(),"PASS",before,planHash()));
 }
 public synchronized Candidate plan(){
  editable();solver=new IncrementalPlanner(stop,actual);draft=solver.plan(witness,accepted.values(),null);
  if(draft==null)hold("RESERVATIONS "+stats());witness=draft.schedule();revision++;return draft;
 }
 static List<String> screen(Vehicle v,List<Vehicle> current,double kg,double area){
  var why=new ArrayList<String>();
  if(v.kg()>kg)why.add("WEIGHT_LIMIT");
  if(v.height()>HeightZoneProfile.JOB.openMaxHeightMm||v.height()>HeightZoneProfile.JOB.coveredMaxHeightMm&&v.length()>HeightZoneProfile.JOB.openLengthMm)why.add("HEIGHT_LIMIT");
  if(v.width()>11600||v.length()>43000||v.width()*(double)v.length()/1e6>area)why.add("SPACE_LIMIT");
  var list=new ArrayList<>(current);list.add(v);
  if(!LoadingGroupPolicy.DEFAULT.allows(list))why.add("GROUP_POLICY");
  return List.copyOf(why);
 }
 public synchronized Decision walkIn(Vehicle v){
  check(phase.equals("BOARDING")&&draft!=null&&!pending()&&v.board()==stop&&v.exit()<original.visits().size()&&!accepted.containsKey(v.id())&&decisions.stream().noneMatch(d->d.vehicleId().equals(""+v.id())),"INVALID_WALK_IN");
  var prior=planHash();double kg=remaining(),area=space();
  var why=screen(v,witness.frames().get(stop).cars().stream().map(Car::v).toList(),kg,area);
  String guard="NOT_RUN";String status;
  if(why.isEmpty()){
   var list=new ArrayList<>(accepted.values());list.add(v);
   var trial=solver.plan(witness,list,v);
   if(trial!=null){draft=trial;accepted.put(v.id(),v);witness=draft.schedule();revision++;guard="PASS";status="ACCEPTED_WALK_IN";}
   else{guard="FAILED";status="REJECTED_CONTINUATION";why=List.copyOf(solver.reasons.keySet());}
  }else status="REJECTED_"+why.getFirst();
  var d=new Decision(stop,""+v.id(),status,why,v,kg,area,guard,prior,planHash());decisions.add(d);return d;
 }
 public synchronized void issue(){
  check(draft!=null&&phase.equals("BOARDING")&&!pending(),"PHASE");
  solver.verify(witness,draft.proof(),accepted.values());prepare(draft.proof());guards.add(draft);
  issueRevision=revision;issueManifest=effective().fingerprint();
  issuedRef=hash(stateHash()+"/"+issueManifest+"/"+planHash()+"/"+queue);
  manifestFingerprint74=hash(HeightZoneProfile.JOB.bind(issueManifest+"/"+new TreeMap<>(actual)));
  planRevision74++;queueVersion74++;confirmedBefore74=0;previousRef74=null;reason74=null;actor74=null;reissuedAt74=null;excluded74.clear();
  issuedHistory74.add(new IssuedRevision(issuedRef,null,planRevision74,queueVersion74,witness,queue));
  unloadCount=(int)ledger.stream().filter(e->e.stop()==stop).count();
  if(!pending())phase="READY_TO_DEPART";
 }
 private String issuedRef,issueManifest;
 private Long issueRevision;
 private int unloadCount;
 synchronized List<String> stability(){return List.copyOf(solver.audit);}
 /** The issued proof sequence, never the coordinate ordering, drives dispatch. */
 public synchronized BoardingQueueSnapshot boardingQueueSnapshot(){
  var rows=new ArrayList<BoardingQueueSnapshot.Item>();
  if(issuedRef!=null)for(var proof:queue){
   var c=proof.vehicle();var v=c.v();int n=rows.size()+1;
   rows.add(new BoardingQueueSnapshot.Item(""+v.id(),n,unloadCount+n,proof.sequence(),
    issuedRef+"/"+proof.sequence(),proof.digest(),v.type().name(),null,v.kg(),v.length(),v.width(),v.height(),
    c.x(),c.z(),0,n<=cursor?"BOARDED":"WAITING"));
  }
  boolean ready=issuedRef!=null&&phase.equals("BOARDING")&&pending();
  var ticket=ready?next():null;var h=HeightZoneProfile.JOB;
  int done=issuedRef==null?0:cursor;
  return new BoardingQueueSnapshot("1.0","V7.3.3",null,null,stop,issuedRef,issueRevision,issuedRef,revision,
   h.name(),h.geometryFingerprint,issueManifest==null?effective().fingerprint():issueManifest,phase,
   ready?"CALLABLE":phase.equals("BOARDING")?"DRAFT":"DISABLED",rows,
   ready?ticket.vehicleId():null,ready?cursor+1:null,ticket,rows.size(),done,rows.size()-done);
 }
 public synchronized Snapshot depart(){
  if(phase.equals("UNLOADING"))hold("UNCONFIRMED_UNLOAD");
  check(phase.equals("READY_TO_DEPART")&&!pending(),"PENDING");
  var planned=witness.frames().get(stop);
  check(frame(planned,stop,accepted.values()).equals(actual),"FIXED_CONFLICT");
  boolean terminal=stop==original.visits().size()-1;
  if(terminal)check(actual.isEmpty()&&ledger.size()==2*accepted.size(),"TERMINAL");
  phase=terminal?"TERMINAL":"DEPARTED";revision++;
  var snap=new Snapshot(stop,revision,history.isEmpty()?null:history.getLast().digest(),stateHash(),
   new Frame(planned.grid(),List.copyOf(actual.values())),planned,hash(HeightZoneProfile.JOB.bind(draft.proof().toString())),draft.source(),phase,List.copyOf(accepted.values()),decisions.stream().filter(d->d.stop()==stop).toList());
  history.add(snap);return snap;
 }
 public synchronized Fixture effective(){
  var visits=original.visits().stream().map(x->new MultiStopPlanner.Stop(x.order(),x.port(),accepted.values().stream().filter(v->v.board()==x.order()).toList())).toList();
  return new Fixture(original.name(),original.seed(),original.revision(),original.profile(),visits,original.initial());
 }
}
