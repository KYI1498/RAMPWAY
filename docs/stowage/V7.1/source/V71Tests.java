package com.project.rampway.stowage;

import java.util.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.stream.Collectors;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;
import com.project.rampway.stowage.FutureSpaceBeam.*;
import com.project.rampway.stowage.FutureSpaceBeam.Path;

public final class V71Tests implements Audit {
    static java.nio.file.Path dir;
    static final Map<String,PrintWriter> files=new LinkedHashMap<>();
    static String scenario,profile,revision,mode,regime;
    static int k,budget,at;
    static List<Stop> visits;
    static List<Vehicle> manifest;
    static int tests,checks;
    static long baseTime;
    static void open(String file,String fields)throws Exception {
        var out=new PrintWriter(dir.resolve(file+".csv").toFile(),"UTF-8");
        files.put(file,out);
        out.println("scenario,profile,revision,strategy,K,regime,budget,rootStop,"+fields);
    }
    static void row(String file,Object... args) {
        var line=new StringBuilder().append(scenario).append(',').append(profile).append(',').append(revision)
                .append(',').append(mode).append(',').append(k).append(',').append(regime).append(',').append(budget).append(',').append(at);
        for(Object item:args) line.append(",\"").append(String.valueOf(item).replace("\"","\"\"")).append('"');
        files.get(file).println(line);
    }
    static void require(boolean ok,String msg) { if(!ok) throw new AssertionError(msg); }
    static void pass(boolean ok,String msg) {
        require(ok,msg); tests++; row("test-results",msg,"PASS");
        System.out.println("PASS "+scenario+" "+profile+" "+mode+" "+regime+" "+k+" "+msg);
    }
    static void rejected(Runnable r,String name) {
        try { r.run(); } catch(IllegalArgumentException|IllegalStateException expected) {pass(true,name);return;}
        throw new AssertionError(name);
    }
    static String hash(Object o) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new AssertionError(ex);}
    }
    static List<Long> ids(List<Vehicle> cars){return cars.stream().map(Vehicle::id).toList();}
    static String pose(State s,Placement p) {
        return p.x()+"|0|"+p.z()+"|0|"+p.lane()+"|"+s.layout().widths().get(p.lane())+"|"+p.vehicle().width()+"|"+p.vehicle().length();
    }
    static Map<VehicleGroup,Integer> groups(State s) {
        var g=new EnumMap<VehicleGroup,Integer>(VehicleGroup.class);
        for(var p:s.cars()) g.merge(VehicleGroup.of(p.vehicle().type()),1,Integer::sum);
        return g;
    }
    static void slots(String kind,int order,int candidate,State s,Vehicle v,String reason,int occurrences) {
        for(int i=0;i<s.layout().widths().size();i++) {
            var q=FutureSpaceBeam.slot(s,v,i);
            var reasons=new ArrayList<String>();
            if(q.width()<v.width()) reasons.add("WIDTH_LIMIT");
            if(!q.orderOK()) reasons.add("BLOCKED_UNLOAD");
            if(q.end()-q.start()<v.length()) {
                reasons.add("INSUFFICIENT_CONTIGUOUS_SPACE");
                if(!q.blockers().isEmpty()) reasons.add("BLOCKED_ENTRY");
                if(v.height()>3000 && q.end()==25100) reasons.add("HEIGHT_ZONE");
            }
            if(!LoadingGroupPolicy.DEFAULT.canAdd(s.cars(),v)) reasons.add("GROUP_LIMIT");
            if(s.kg()+v.kg()>175277) reasons.add("WEIGHT_LIMIT");
            row("future-space-results",kind,order,candidate,v.id(),v.board(),v.exit(),i,q.x(),q.width(),q.start(),q.end(),
                    q.end()-q.start(),v.length(),v.width(),v.height(),q.blockers(),q.fits(),reasons);
            if(!reason.isEmpty()) row("rejection-results",kind,order,candidate,v.id(),v.type(),i,q.width(),q.x()-v.width()/2d,
                q.x()+v.width()/2d,q.end()-v.length(),q.end(),v.width(),v.length(),v.height(),q.blockers(),q.start(),
                q.end(),groups(s),s.kg(),v.kg(),s.kg()+v.kg(),175277,reason,reasons,"LOCAL_ONLY",occurrences);
        }
    }
    record Failure(int depth,int parent,int id,State state,Vehicle v,String reason) {}
    final Map<String,Failure> samples=new LinkedHashMap<>();
    final Map<String,Integer> counts=new HashMap<>();
    public void rejected(int depth,int parent,int candidate,State left,State packed,Vehicle v,String reason) {
        String key=depth+"/"+v.id()+"/"+reason;
        counts.merge(key,1,Integer::sum);
        samples.putIfAbsent(key,new Failure(depth,parent,candidate,packed,v,reason));
    }
    public void layer(int depth,List<Node> nodes,List<Node> kept,int duplicates,int calls) {
        var selected=new HashSet<Integer>();
        for(var n:kept) selected.add(n.id());
        for(var n:nodes) row("beam-search-results","VIRTUAL",depth,n.root(),n.id(),n.parent(),calls,kept.size(),
            nodes.size()-kept.size(),duplicates,n.source(),selected.contains(n.id()),n.missing().isEmpty(),n.missing(),
            n.firstFailure(),n.peak(),n.sum(),n.mx(),n.mz(),n.risk());
    }
    void flushSamples() {
        samples.forEach((key,f)->slots("VIRTUAL_SAMPLE",at+f.depth,f.id,f.state,f.v,f.reason,counts.get(key)));
    }
    static void validate(String kind,State left,State state,Stop stop) {
        int i=stop.order();
        var additions=stop.requests().stream().filter(v->state.ids().contains(v.id())).toList();
        FixedPlacementValidator.transition(left,state,Set.of(),additions);
        FixedPlacementValidator.validate(state,i);
        double mass=0,mx=0,mz=0;
        var seen=new HashSet<Long>();
        for(var p:state.cars()) {
            var v=p.vehicle();
            require(seen.add(v.id()) && v.board()<=i && i<v.exit(),"occupancy");
            double x0=p.x()-v.width()/2d,x1=p.x()+v.width()/2d,z0=p.z()-v.length()/2d,z1=p.z()+v.length()/2d;
            require(x0>=-5800 && x1<=5800 && z0>=6600 && z1<=49600 && (x1<=-1400 || x0>=1400 || z1<=41900),"boundary");
            require(z1<=25100 || v.height()<=3000,"height");
            double gap=Double.POSITIVE_INFINITY;
            for(var q:state.cars()) if(p!=q) {
                double dx=Math.abs(p.x()-q.x())-(v.width()+q.vehicle().width())/2d;
                double dz=Math.abs(p.z()-q.z())-(v.length()+q.vehicle().length())/2d;
                gap=Math.min(gap,Math.max(dx,dz));
                if(p.lane()==q.lane() && p.z()<q.z()) require(v.exit()<=q.vehicle().exit(),"order");
            }
            require(gap>=600,"spacing");
            row("clearance-validation",kind,i,v.id(),gap,"PASS");
            row("height-validation",kind,i,v.id(),v.height(),z1,25100,"PASS");
            row("placement-results",kind,i,v.id(),p.x(),0,p.z(),0,p.lane(),state.layout().widths().get(p.lane()),
                x0,x1,z0,z1,left.ids().contains(v.id()));
            mass+=v.kg(); mx+=v.kg()*p.x()/1000; mz+=v.kg()*(p.z()-28100)/1000;
        }
        for(var p:left.cars()) {
            var q=state.cars().stream().filter(x->x.vehicle().id()==p.vehicle().id()).findFirst().orElseThrow();
            require(pose(left,p).equals(pose(state,q)),"fixed");
            row("fixed-placement-validation",kind,i,p.vehicle().id(),pose(left,p),pose(state,q),true,0,0,"PASS");
            checks++;
        }
        var b=state.balance(i);
        double e=mass==0?0:Math.hypot(mx/6.4,mz/22.1)/mass;
        require(mass<=175277 && b.weightKg()==mass && Math.abs(e-b.centerScore())<1e-10 &&
                Math.abs(e*mass/175277-b.weightedScore())<1e-10 && Math.abs(mx-b.mxKgM())<1e-6 && Math.abs(mz-b.mzKgM())<1e-6,"balance");
        row("leg-results",kind,i,mass,b.gxMm(),b.gzMm(),b.centerScore(),b.weightedScore(),mx,mz,new TreeSet<>(seen));
    }

    record Forecast(int root,int visit,Set<Long> ids,State state) {}
    static List<Path> initial=List.of();
    static Path run(Strategy baseline,int width,int total,Path seed) {
        k=width; budget=total; mode=baseline==null?"BEAM_FULL_VOYAGE":baseline.name();
        var states=new ArrayList<State>();
        var predictions=new ArrayList<Forecast>();
        var boarded=new TreeSet<Long>();
        var actualIds=new TreeSet<Long>();
        State arrival=State.empty();
        Revision rev=new Revision(revision,visits);
        Path carry=seed;
        int misses=0,first=-1,worst=-1,expanded=0,validated=0,inner=0;
        double peak=0,sum=0,mx=0,mz=0,e=0;
        long searchNs=0,clock=System.nanoTime();
        for(at=0;at<visits.size();at++) {
            var stop=visits.get(at);
            var due=arrival.cars().stream().filter(p->p.vehicle().exit()==stop.order()).map(p->p.vehicle().id()).toList();
            var left=unload(arrival,at,List.copyOf(due));
            var snapshot=hash(left);
            Proposal proposal;
            long tic=System.nanoTime();
            if(baseline!=null) {
                proposal=plan(left,visits.subList(at,visits.size()),baseline);
                searchNs+=System.nanoTime()-tic;
                expanded+=proposal.evaluated();
                for(int j=0;j<proposal.forecast().size();j++) predictions.add(new Forecast(at,at+j+1,proposal.forecast().get(j),null));
            } else {
                var audit=new V71Tests();
                if(at>0) carry=carry.tail(left);
                int per=total/visits.size()+(at<total%visits.size()?1:0);
                var decision=FutureSpaceBeam.search(left,rev, width,per,at==0?initial:List.of(carry),audit);
                var st=decision.stats();
                searchNs+=st.totalNs(); inner+=st.calls(); expanded+=st.evaluated(); validated+=st.validated();
                audit.flushSamples();
                proposal=decision.proposal();
                carry=decision.prediction();
                row("beam-timing",per,st.evaluated(),st.calls(),st.validated(),st.duplicates(),st.retained(),st.pruned(),
                        st.source(),st.limited()?"LAYER_LIMIT":"EXHAUSTED_GENERATOR",st.generationNs()/1e6,
                        st.validationNs()/1e6,(st.totalNs()-st.generationNs()-st.validationNs())/1e6,st.totalNs()/1e6);
                State replay=left;
                for(int j=0;j<carry.steps().size();j++) {
                    var future=visits.get(at+j);
                    if(j>0) replay=FutureSpaceBeam.discharged(replay,future);
                    var planned=carry.steps().get(j);
                    validate("VIRTUAL",replay,planned,future);
                    var add=new TreeSet<>(planned.ids());add.removeAll(replay.ids());
                    var absent=future.requests().stream().filter(v->!add.contains(v.id()))
                            .map(v->new StowageEngine.Rejection(v.id(),"FORECAST_MISS")).toList();
                    var trial=new Proposal(future,replay,planned,absent,List.of(),0,0);
                    replay=confirm(trial,add).actual();
                    require(replay.equals(planned),"deterministic replay");
                    if(j>0) predictions.add(new Forecast(at,at+j,planned.ids(),planned));
                }
            }
            require(snapshot.equals(hash(left)),"branch mutation");
            misses+=proposal.futureMisses();
            var chosen=proposal.candidate();
            var added=new TreeSet<>(chosen.ids());added.removeAll(left.ids());
            if(!proposal.complete() && first<0) {
                first=at;
                var hold=confirm(proposal,List.of());
                require(!hold.ready() && hold.actual().ids().equals(left.ids()),"invalid hold");
                validate("HOLD",left,hold.actual(),stop);
            }
            var event=confirm(proposal,added);
            require(event.ready()==proposal.complete() && event.actual().equals(chosen),"commit");
            String kind=first<0?"ACTUAL":"DIAGNOSTIC";
            if(first<0) actualIds.addAll(added);
            validate(kind,left,chosen,stop);
            for(var v:manifest) if(v.board()>at && v.width()>=2300) slots(kind,at,0,chosen,v,"",1);
            for(var v:stop.requests()) if(!added.contains(v.id())) {
                slots(kind+"_FIXED",at,0,left,v,"CONFIRMED_SET_UNSATISFIED",1);
                slots(kind+"_PACKED",at,0,chosen,v,"SEARCH_LIMIT",1);
            }
            row("stop-results",kind,at,stop.port(),arrival.ids(),due,left.ids(),ids(stop.requests()),added,
                proposal.rejected(),chosen.ids(),chosen.kg(),first<0?"COMMITTED":first==at?"HOLD":"DIAGNOSTIC_ONLY");
            arrival=event.actual();
            states.add(arrival);boarded.addAll(added);
            var b=arrival.balance(at);
            if(b.weightedScore()>peak){peak=b.weightedScore();worst=at;}
            sum+=b.weightedScore();e=Math.max(e,b.centerScore());
            mx=Math.max(mx,Math.abs(b.mxKgM()));mz=Math.max(mz,Math.abs(b.mzKgM()));
            rev=rev.tail();
        }
        int unexpected=0,known=0,changed=0;
        for(var f:predictions) {
            var observed=states.get(f.visit);
            var expectedHash=hash(f.state==null?new TreeSet<>(f.ids):f.state);
            var actualHash=hash(f.state==null?new TreeSet<>(observed.ids()):observed);
            if(!expectedHash.equals(actualHash)) changed++;
            for(var v:visits.get(f.visit).requests()) {
                boolean predicted=f.ids.contains(v.id()),loaded=observed.ids().contains(v.id());
                if(!loaded) {if(predicted) unexpected++; else known++;}
                row("forecast-validation",f.root,f.visit,v.id(),predicted,loaded,expectedHash,actualHash,
                    f.state==null?"IDS":"STATE",predicted==loaded?loaded?"MATCH":"KNOWN_MISS":loaded?"RECOVERED":"UNEXPECTED_MISS",
                    false,true,first>=0 && f.visit>=first?"DIAGNOSTIC":"ACTUAL");
            }
        }
        var missing=new TreeSet<>(ids(manifest));missing.removeAll(boarded);
        var special=manifest.stream().filter(v->boarded.contains(v.id()) && (v.type()==VehicleType.MIXER || v.type()==VehicleType.TRAILER))
            .map(v->v.type()+"-"+v.id()).toList();
        require(arrival.ids().isEmpty() && (first<0)==missing.isEmpty(),"terminal");
        if(seed!=null) {
            int prior=0;
            for(int i=0;i<visits.size();i++) for(var v:visits.get(i).requests())
                if(seed.steps().get(i).ids().contains(v.id())) prior++;
            require(boarded.size()>=prior && expanded<=total,"incumbent or budget regression");
        }
        if(baseline==Strategy.FULL_VOYAGE) baseTime=searchNs;
        at=0;
        row("lookahead-comparison",681,manifest.size(),boarded.size(),boarded,missing,first<0,first>=0,first,actualIds.size(),special,
                e,peak,sum/(visits.size()-1),worst,mx,mz,misses,known,unexpected,changed,predictions.size(),baseline!=Strategy.REACTIVE,
                expanded,baseline==null?inner:"NA",validated,searchNs/1e6,(System.nanoTime()-clock)/1e6,
                baseline==null?(baseTime+searchNs)/1e6:searchNs/1e6);
        pass(true,"validated admission including diagnostics "+boarded.size()+"/"+manifest.size()+" missing "+missing);
        return new Path(new Revision(revision,visits),State.empty(),states);
    }
    // Necessary conditions for the locked straight-lane geometry. Test data
    // and dimensions come from the manifest, never from planner decisions.
    static void bound(int visit) {
        var active=manifest.stream().filter(v->v.board()<=visit && v.exit()>visit).toList();
        var broad=active.stream().filter(v->v.width()>=2420).toList();
        var medium=active.stream().filter(v->v.width()>=1835).toList();
        int min=active.stream().mapToInt(Vehicle::width).min().orElseThrow();
        int length=active.stream().mapToInt(Vehicle::length).sum();
        int broadLength=broad.stream().mapToInt(Vehicle::length).sum()+600*(broad.size()-1);
        int mediumLength=medium.stream().mapToInt(Vehicle::length).sum();
        int minimumFive=active.stream().mapToInt(Vehicle::width).max().orElseThrow()+2420+3*min+4*600;
        // At least two lanes >=2420 and a third >=1835. At most two
        // centres per side can clear the casing even with minimum-width cars.
        int required=length+600*(active.size()-4);
        double clear=1400+min/2d;
        double inner=Math.max(5800-1835-600-2420/2d,5800-2420-600-1835/2d);
        require(length>3*43000 && broadLength>43000 && mediumLength>2*43000,"lane lower bounds");
        require(clear+2*(min+600)+min/2d>5800 && inner<clear,"one lane must hit casing");
        require(required>3*43000+35300 && minimumFive>11600 && 6*min+5*600>11600,"no simultaneous full set");
        row("capacity-proof",visit,active.size(),length,min,broadLength,mediumLength,clear,inner,required,
            3*43000+35300,minimumFive,11600,"INFEASIBLE_FULL_SET_STRAIGHT_LANES");
        pass(true,"necessary bounds for simultaneous set");
    }
    static void extra() {
        scenario="Boundary";profile="PDF_REFERENCE";mode="BEAM_FULL_VOYAGE";regime="TEST";k=8;budget=100;
        var car=V63Tests.vehicle(1,0,1,0,2);
        var next=V63Tests.vehicle(2,0,1,1,2);
        var a=new Stop(0,"A",List.of(car));var b=new Stop(1,"B",List.of(next));var end=new Stop(2,"A",List.of());
        var revision1=new Revision("1",List.of(a,b,end));
        var s=State.empty();var audit=new Audit(){};
        var old=FutureSpaceBeam.search(s,revision1,8,100,List.of(),audit);
        var saved=old.prediction();
        var retry=FutureSpaceBeam.search(s,revision1,1,3,List.of(saved),audit);
        pass(retry.proposal().complete() && retry.proposal().futureMisses()==0 && retry.stats().limited(),"pruning seed retained");
        var loaded=confirm(old.proposal(),List.of(1L)).actual();
        var changed=new Vehicle(2,next.type(),next.priority(),next.length(),next.width(),next.height(),2000,1,2);
        for(var list:List.of(List.<Vehicle>of(),List.of(changed),List.of(next,V63Tests.vehicle(3,0,1,1,2)))) {
            var rev=new Revision("2",List.of(new Stop(1,"B",list),end));
            var alt=FutureSpaceBeam.search(loaded,rev,8,100,List.of(saved.tail(loaded)),audit);
            row("forecast-validation",0,1,"REVISION",saved.steps().get(1).ids(),alt.proposal().candidate().ids(),
                hash(saved.steps().get(1)),hash(alt.proposal().candidate()),"STATE","INPUT_CHANGE",true,true,"TEST");
            pass(alt.proposal().complete() && alt.proposal().candidate().kg()==car.kg()+list.stream().mapToDouble(Vehicle::kg).sum()
                && !alt.stats().source().startsWith("SEED") && loaded.ids().equals(Set.of(1L)),"replan requests "+list);
        }
        var pending=unload(loaded,2,List.of());
        rejected(()->FutureSpaceBeam.search(pending,new Revision("3",List.of(end)),8,100,List.of(),audit),"unconfirmed retained");
        pass(pending.equals(loaded) && unload(loaded,2,List.of(1L,1L)).ids().isEmpty(),"duplicate events and revisit");
        rejected(()->V63Tests.vehicle(1,0,1,2,2),"invalid OD");
        var mirror=new HashSet<State>();
        for(double x:new double[]{-2400,2400}) mirror.add(new State(new Layout(List.of(1900),List.of(x)),
                List.of(new Placement(car,0,x,30000,1))));
        pass(mirror.size()==2 && mirror.stream().map(t->t.balance(0).weightedScore()).distinct().count()==1,"equal score distinct states");
        rejected(()->FutureSpaceBeam.search(loaded,revision1,8,100,List.of(saved),audit),"no same-visit loaded input");
        pass(s.ids().isEmpty() && saved.steps().getFirst().equals(loaded),"prediction isolated");
    }
    static void setup() throws Exception {
        open("capacity-proof","order,count,length,minWidth,broadOneLane,mediumBodyLength,requiredCenter,maxInnerCenter,required4,available4,required5Width,availableWidth,result");
        open("scenario-requests","id,type,length,width,height,kg,board,exit,confirmed");
        open("lookahead-comparison","seed,requested,accepted,acceptedIds,missingIds,allAccepted,diagnostic,firstFailure,committedBeforeHold,specialAccepted,maxE,maxEw,meanEw,worstStop,maxAbsMx,maxAbsMz,forecastMisses,knownMiss,unexpectedMiss,changedSnapshots,forecastLegs,forecastRun,expanded,innerCalls,validated,searchMs,wallMs,searchPlusV7FullMs");
        open("beam-search-results","phase,depth,root,state,parent,layerExpanded,layerRetained,layerPruned,layerDedup,source,retained,feasible,missing,firstFailure,maxEw,sumEw,maxMx,maxMz,slotRisk");
        open("beam-timing","allowance,evaluated,generatorCalls,validated,dedup,retained,pruned,incumbent,termination,generationMs,validationMs,rolloutAndTraceMs,totalMs");
        open("future-space-results","phase,visit,candidate,id,board,exit,lane,x,laneWidth,zStart,zEnd,lengthAvailable,length,width,height,blockers,slotFits,causes");
        open("rejection-results","phase,visit,candidate,id,type,lane,laneWidth,x0,x1,z0,z1,width,length,height,blockers,start,end,groups,kg,addedKg,totalKg,cap,reason,causes,certainty,sampledCount");
        open("forecast-validation","predictionFrom,visit,id,expected,loaded,predictionHash,observedHash,keyType,outcome,inputChanged,replanned,phase");
        open("stop-results","phase,visit,port,arrival,off,residual,requested,loaded,rejected,departureOrDiagnostic,kg,status");
        open("leg-results","phase,visit,W,Gx_mm,Gz_mm,E,Ew,Mx,Mz,ids");
        open("placement-results","phase,visit,id,x,y,z,yaw,lane,laneWidth,minX,maxX,minZ,maxZ,fixed");
        open("fixed-placement-validation","phase,visit,id,before,after,same,missing,duplicate,result");
        open("clearance-validation","phase,visit,id,minGap,result");
        open("height-validation","phase,visit,id,height,zMax,limitStarts,result");
        open("test-results","test,status");
    }
    public static void main(String[] args)throws Exception {
        dir=java.nio.file.Path.of(args[0]);
        setup();
        try {
            var rows=Files.readAllLines(dir.resolve("baseline/scenario-requests.csv"));
            for(String sc:List.of("S1","S2")) for(int pr=0;pr<2;pr++) {
                scenario=sc;profile=V63Tests.profile(pr);at=0;mode="INPUT";regime="V7";k=0;budget=10000;
                var cars=new ArrayList<Vehicle>();
                for(String line:rows) if(line.startsWith(sc+","+profile+",")) {
                    var p=line.replace("\"","").split(",");
                    var v=V63Tests.vehicle(Long.parseLong(p[2]),VehicleType.valueOf(p[3]).ordinal(),pr,
                        Integer.parseInt(p[8]),Integer.parseInt(p[9]));
                    require(v.kg()==Double.parseDouble(p[7]) && v.length()==Integer.parseInt(p[4]) &&
                        v.width()==Integer.parseInt(p[5]) && v.height()==Integer.parseInt(p[6]) && Boolean.parseBoolean(p[10]),"fixture");
                    cars.add(v);
                }
                manifest=List.copyOf(cars);visits=V7Tests.route(manifest);revision=hash(visits);
                for(var v:manifest) row("scenario-requests",v.id(),v.type(),v.length(),v.width(),v.height(),v.kg(),v.board(),v.exit(),true);
                if(sc.equals("S1")) bound(2);
                Path base=null;
                for(var strategy:Strategy.values()) base=run(strategy,0,10000,null);
                var prior=new HashMap<Integer,Path>();
                for(String experiment:List.of("FIXED","SCALED")) {
                    regime=experiment;
                    Path seed=base;
                    for(int width:new int[]{8,16,32}) {
                        var inputs=new LinkedHashSet<Path>();inputs.add(base);inputs.add(seed);
                        if(prior.containsKey(width)) inputs.add(prior.get(width));
                        initial=List.copyOf(inputs);
                        var trial=run(null,width,experiment.equals("FIXED")?2500:width*500,seed);
                        prior.put(width,trial);
                        seed=trial;
                    }
                }
            }
            var original=Files.readAllLines(dir.resolve("baseline/test-results.csv"));
            require(original.size()==61 && original.stream().skip(1).allMatch(x->x.endsWith("\"PASS\"")),"baseline");
            pass(true,"60 original regressions confirmed in baseline/test-results.csv");
            extra();
            System.out.println("PASS V71 tests="+tests+" selected fixed checks="+checks);
        } finally {for(var out:files.values()){out.close();if(out.checkError()) throw new IOException("CSV");}}
    }
}

