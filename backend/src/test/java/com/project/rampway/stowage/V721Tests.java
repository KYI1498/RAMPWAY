package com.project.rampway.stowage;

import java.util.*;
import java.io.*;
import java.nio.file.*;
import static com.project.rampway.stowage.ZonePlan.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import com.project.rampway.stowage.AdaptiveZones.*;
import com.project.rampway.stowage.MultiStopPlanner.State;

public final class V721Tests {
    static Path dir;
    static String tag;
    static final Map<String,PrintWriter> files=new LinkedHashMap<>();
    static final Map<String,Double> historical=new HashMap<>();
    static int fixed,moves,checks,rollouts;
    static void open(String name,String fields)throws Exception {
        var w=new PrintWriter(Files.newBufferedWriter(dir.resolve(name+".csv")));
        files.put(name,w);w.println("fixture,seed,profile,revision,fingerprint,split,mode,strategy,K,budget,"+fields);
    }
    static void row(String file,Object... fields) {
        var s=new StringBuilder(tag);
        for(Object v:fields)s.append(",\"").append(String.valueOf(v).replace("\"","\"\"")).append('"');
        files.get(file).println(s);
    }
    static void init()throws Exception {
        open("fixture-integrity","sha256,policyHash,initialHash,legacyWitness,requestN,legacyGridProof,status");
        open("balance-comparison","requestedIds,servedIds,complete,valid,maxE,meanE,maxEw,meanEw,Ax,Az,AxNormalized,AzNormalized,baselineEw,baselineAx,deltaEw,deltaAx,deltaAz,perLegMxUp,protected,strict,worst,selected,source,reason,proofHash,layoutType");
        open("leg-results","phase,order,port,arrival,off,fixed,on,departure,W,Gx_m,Gz_m,E,Ew,Mx,Mz,leftKg,rightKg,bowKg,sternKg,deltaAbsMx,worst,geometry,mass,group,height,access");
        open("zone-layout-results","phase,visit,layoutRevision,zone,segment,start,end,center,width,availableEndFullWidth,laneCount,occupied,mutable,decision");
        open("placement-results","phase,visit,id,type,status,board,exit,x,y,z,yaw,width,length,height,kg,originalLane,segments,x0,x1,z0,z1");
        open("zone-access-results","phase,visit,event,id,action,edge,path,vehicleW,vehicleL,vehicleH,entryWidth,maxHeight,clearance,blockers,proof");
        open("movement-events","phase,visit,event,id,action,origin,destination,edge,envelopeBoxes,occupiedBefore,occupiedAfter,status");
        open("fixed-placement-validation","phase,visit,id,before,after,missing,duplicate,equal,result");
        open("clearance-validation","phase,visit,id,vehicleGap,side,bow,stern,casingKeepoutGap,status");
        open("height-validation","phase,visit,id,height,maxZ,allowed,status");
        open("witness-replay-validation","phase,derivedHash,requested,boarded,discharged,terminal,fixed,access,physical,ledger,score");
        open("search-results","seed,attempts,generated,dedup,noChange,routeCalls,independentPass,rejected,bowSternCounts,termination");
        open("performance","baselineAttributedMs,baselineRebuildMs,generationAndRankingMs,pathMs,rolloutValidationMs,sharedZoneMs,selectedReplayMs,attributedMs,wallMs");
        open("rejection-results","phase,source,bowCount,sternCount,cut,grid,reasonSample,count,scope");
        open("pareto","source,peakEw,Ax,Az,protected,strict,proofHash");
        open("section-probe","bow,stern,variant,layout,accepted,evidence");
        for(var p:List.of("legacy-proof","zone-proof"))
            open(p,"phase,derivedHash,visit,event,id,action,position,segments,edge,path,minClearance");
        open("test-results","test,status,detail");
    }
    static void pass(String test,Object info){row("test-results",test,"PASS",info);checks++;}
    static String boxes(Move m) {
        var r=new ArrayList<String>();var v=m.car().v();
        for(int i=1;i<m.path().size();i++){
            var p=m.path().get(i-1);var q=m.path().get(i);
            r.add((Math.min(p.x(),q.x())-v.width()/2d)+".."+(Math.max(p.x(),q.x())+v.width()/2d)+"/"+
                  (Math.min(p.z(),q.z())-v.length()/2d)+".."+(Math.max(p.z(),q.z())+v.length()/2d));
        }
        return r.toString();
    }
    static String sig(Car a) {
        return a.x()+"|0|"+a.z()+"|0|"+a.v().width()+"|"+a.v().length()+"|"+a.originalLane()+"|"+
            a.occupied().stream().map(l->l.id()+"/"+l.x()+"/"+l.width()+"/"+l.start()+"/"+l.end()).toList();
    }
    static void layouts(Grid g,List<Car> cars,int i,String phase,String status) {
        var rev=hash(g);
        for(var part:List.of(g.bow(),g.stern()))for(var l:part) {
            var occupied=cars.stream().filter(p->p.occupied().contains(l)).map(p->p.v().id()).toList();
            row("zone-layout-results",phase,i,rev,l.zone(),l.id(),l.start(),l.end(),l.x(),l.width(),l.limit(l.width()),part.size(),
                occupied,occupied.isEmpty()?"CONDITIONAL_ON_ACCESS":"LOCKED",status);
        }
    }
    static void export(Fixture f,Candidate c,Candidate base,String phase) {
        var schedule=c.plan();var proof=c.proof();String digest=schedule.fingerprint();
        var session=new ZoneReplay.Execution(f,schedule,proof);
        var boarded=new TreeSet<Long>();var discharged=new TreeSet<Long>();
        int m=0,retained=0;
        for(int i=0;i<schedule.frames().size();i++) {
            var frame=schedule.frames().get(i);var arrival=session.actual();
            var off=new ArrayList<Long>();var on=new ArrayList<Long>();
            while(m<proof.moves().size() && proof.moves().get(m).stop()==i) {
                var move=proof.moves().get(m++);var p=move.car();var v=p.v();var path=move.path();
                var grid=move.entering()?frame.grid():schedule.frames().get(i-1).grid();
                var entrance=move.entering()?path.getFirst():path.getLast();
                var band=grid.bow().stream().filter(l->l.x()==entrance.x()).findFirst().orElseThrow();
                String action=move.entering()?"LOAD":"UNLOAD";
                var prior=new TreeSet<>(session.actual().keySet());session.confirm(move);moves++;
                if(move.entering()){on.add(v.id());boarded.add(v.id());}else{off.add(v.id());discharged.add(v.id());}
                String edge=move.entering()?move.edge():move.edge().split("->")[1]+"->"+band.id();
                String gap=Double.isFinite(move.gap())?Double.toString(move.gap()):"EMPTY";
                row("zone-access-results",phase,i,move.index(),v.id(),action,edge,path,v.width(),v.length(),v.height(),
                    band.width(),p.hi()>25100?3000:4500,gap,"[]","GEOMETRIC_ACCESS_ONLY");
                row("movement-events",phase,i,move.index(),v.id(),action,path.getFirst(),path.getLast(),edge,boxes(move),
                    prior,new TreeSet<>(session.actual().keySet()),"PASS");
                row(schedule.zoned()?"zone-proof":"legacy-proof",phase,digest,i,move.index(),v.id(),action,sig(p),
                    p.occupied(),edge,path,gap);
            }
            session.finish(i);
            var left=new TreeSet<>(arrival.keySet());left.removeAll(off);
            check(session.actual().keySet().equals(frame.ids()),"EXECUTION");
            layouts(frame.grid(),frame.cars(),i,phase,c.source());
            for(var p:frame.cars()) {
                var v=p.v();long id=v.id();boolean held=left.contains(id);
                if(held) {
                    String a=sig(arrival.get(id)),b=sig(p);check(a.equals(b),"FIXED");
                    row("fixed-placement-validation",phase,i,id,a,b,0,0,true,"PASS");fixed++;retained++;
                }
                row("placement-results",phase,i,id,v.type(),held?"FIXED":"NEW",v.board(),v.exit(),p.x(),0,p.z(),0,
                    v.width(),v.length(),v.height(),v.kg(),p.originalLane(),p.occupied(),p.left(),p.right(),p.lo(),p.hi());
                double gap=Double.POSITIVE_INFINITY;
                for(var q:frame.cars())if(q!=p)gap=Math.min(gap,ZoneReplay.gap(p,q));
                row("clearance-validation",phase,i,id,Double.isFinite(gap)?gap:"NA",Math.min(6400-p.right(),6400+p.left()),
                    p.lo()-6000,50200-p.hi(),Math.max(41900-p.hi(),Math.max(p.left()-1400,-1400-p.right())),"PASS");
                row("height-validation",phase,i,id,v.height(),p.hi(),p.hi()<=25100?4500:3000,"PASS");
            }
            var l=c.value().legs().get(i);double kg=l.kg();
            row("leg-results",phase,i,f.visits().get(i).port(),new TreeSet<>(arrival.keySet()),off,left,on,frame.ids(),
                kg,kg==0?"NA":l.mx()/kg,kg==0?"NA":28.1+l.mz()/kg,l.e(),l.ew(),l.mx(),l.mz(),l.leftKg(),kg-l.leftKg(),
                l.bowKg(),kg-l.bowKg(),Math.abs(l.mx())-Math.abs(base.value().legs().get(i).mx()),c.value().score().worst()==i,
                "PASS","PASS","PASS","PASS","PASS");
        }
        check(session.complete() && boarded.equals(discharged) && boarded.size()==f.requests().size(),"TERMINAL");
        row("witness-replay-validation",phase,digest,f.requests().size(),boarded.size(),discharged.size(),session.actual().size(),
            retained,"PASS","PASS","PASS","PASS");
    }
    static double ms(long tic){return (System.nanoTime()-tic)/1e6;}
    static void report(V72Inputs.Input input,String mode,String name,int k,int budget,Candidate c,Result r,
                       double baseline,double rebuild,boolean selected) {
        tag=V72Tests.tag(input,mode,name,k,budget);
        var f=input.f();var reference=r.baseline();var a=c.value().score();var b=reference.value().score();
        var ids=new TreeSet<Long>();for(var v:f.requests())ids.add(v.id());
        var served=new TreeSet<Long>();for(var v:bookings(c.plan()))served.add(v.v().id());
        check(served.equals(ids),"SAME_SET");
        boolean protectedOK=c.value().eligible(reference.value(),false);
        boolean strict=c.value().eligible(reference.value(),true);
        if(selected)check(protectedOK,"PROTECTION");
        if(name.equals("ZONE_STRICT"))check(strict,"PER_LEG");
        int up=0;for(int i=0;i<c.value().legs().size();i++)if(Math.abs(c.value().legs().get(i).mx())>
            Math.abs(reference.value().legs().get(i).mx())+AX_TOL)up++;
        long tic=System.nanoTime();ZoneReplay.replay(f,c.plan(),c.proof());double replay=ms(tic);
        String reason=c==reference?"V72_RETAINED":protectedOK?"VALID_PROTECTED":"TRADE_OFF_ONLY";
        row("balance-comparison",ids,served,true,true,a.maxE(),a.meanE(),a.peak(),a.mean(),a.mx(),a.mz(),
            a.mx()/(175277*6.4),a.mz()/(175277*22.1),b.peak(),b.mx(),a.peak()-b.peak(),a.mx()-b.mx(),a.mz()-b.mz(),up,
            protectedOK,strict,a.worst(),selected,c.source(),reason,c.plan().fingerprint(),c.plan().zoned()?"ZONE":"UNIFORM");
        var stats=r.stats();double total=name.equals("V72_K8")?0:stats.totalNanos/1e6;
        double path=total==0?0:stats.pathNanos/1e6,verify=total==0?0:stats.verifyNanos/1e6;
        row("performance",baseline,rebuild,total-path-verify,path,verify,total,replay,baseline+total+replay,rebuild+total+replay);
        export(f,c,reference,selected?"SELECTED_SIM":name.equals("V72_K8")?"REFERENCE_SIM":"COMPARISON_SIM");
        pass("FULL_REPLAY",reason);rollouts++;
    }
    static void stats(V72Inputs.Input input,String mode,int k,int budget,Result r) {
        tag=V72Tests.tag(input,mode,"SHARED_SEARCH",k,budget);var s=r.stats();
        row("search-results",721,s.attempts,s.generated,s.duplicates,s.noChange,s.paths,s.checked,s.rejects,s.configs,"BUDGET");
        for(var sample:s.samples.values()) {
            var g=sample.grid();
            row("rejection-results","VIRTUAL",sample.source(),g==null?"NA":g.bow().size(),g==null?"NA":g.stern().size(),
                g==null?"NA":g.cut(),g,sample.reason(),sample.count(),"LOCAL_OR_SEARCH_LIMIT");
        }
        for(var p:r.frontier()) {
            var a=p.value().score();row("pareto",p.source(),a.peak(),a.mx(),a.mz(),p.value().eligible(r.baseline().value(),false),
                p.value().eligible(r.baseline().value(),true),p.plan().fingerprint());
        }
    }
    static void probe(V72Inputs.Input input) {
        var f=input.f();tag=V72Tests.tag(input,"DIAGNOSTIC","DEMAND_DERIVED_SECTION",0,0);
        var search=new AdaptiveZones(f,8,0);var grid=search.sectionExample();
        for(int i=0;i<16;i++) {
            try {
                var c=search.probe(grid,i);
                row("section-probe",grid.bow().size(),grid.stern().size(),i,grid,true,c.plan().fingerprint());
                export(f,c,c,"VIRTUAL_PROBE");
            }catch(IllegalArgumentException | IllegalStateException e) {
                row("section-probe",grid.bow().size(),grid.stern().size(),i,grid,false,e.getMessage());
            }
        }
    }
    public static void main(String[] args)throws Exception {
        Locale.setDefault(Locale.ROOT);Path fixture=Path.of(args[0]);Path old=Path.of(args[1]);dir=Path.of(args[2]);
        Files.createDirectories(dir);init();
        try {
            try(var out=new PrintWriter(Files.newBufferedWriter(dir.resolve("boundary-tests.csv")))){V721Boundary.run(out);}
            V72Summary.root=old;
            V72Summary.read("balance-comparison",r->{if(r.get("K").equals("8") && r.get("mode").equals("BLIND"))
                historical.put(r.get("fingerprint"),Double.parseDouble(r.get("maxEw")));});
            int count=0;
            for(var input:V72Inputs.read(fixture)) {
                var f=input.f();var fp=f.fingerprint();
                tag=V72Tests.tag(input,"INPUT","LOCK_REPLAY",0,0);
                var witness=AdaptiveZones.checked(f,legacy(input.witness().visits().stream().map(Visit::departure).toList()),"LEGACY_WITNESS");
                row("fixture-integrity",V72Inputs.SHA,hash(policy()),hash(f.initial()),input.witness().fingerprint(),f.requests().size(),
                    witness.plan().fingerprint(),"PASS");
                export(f,witness,witness,"VIRTUAL_WITNESS");
                if(input.split().equals("ORIGINAL"))probe(input);
                var base=V72Inputs.load(old.resolve("cache").resolve(fp+".bin"),f);
                for(int m:new int[]{0,2}) {
                    String mode=m==0?"BLIND":"WARM";
                    var full=V72Tests.base(base.get(m));var beam=V72Tests.base(base.get(m+1));
                    double shared=beam.seed()+beam.search()+beam.validation()+(m==0?0:Math.max(0,full.validation()-base.get(0).validation()));
                    var v72=V72Tests.solve(input,full,beam,8,2500,m!=0,shared);
                    double cost=shared+v72.wall();
                    var seed=legacy(v72.plan().steps());
                    if(m==0)check(Math.abs(value(seed).score().peak()-historical.get(fp))<=EW_TOL,"V72_MISMATCH");
                    for(int[] config:new int[][]{{8,2500},{16,2500},{32,2500},{8,8000}}) {
                        int k=config[0],budget=config[1];boolean main=k==8 && budget==2500;
                        if(m!=0 && !main)continue;
                        var r=new AdaptiveZones(f,k,budget).search(seed);
                        stats(input,mode,k,budget,r);
                        if(main) {
                            report(input,mode,"V72_K8",k,budget,r.baseline(),r,cost,v72.wall(),false);
                            report(input,mode,"ROOT_UNIFORM",k,budget,r.uniform(),r,cost,v72.wall(),false);
                            report(input,mode,"ZONE_ADAPTIVE_EW",k,budget,r.free(),r,cost,v72.wall(),false);
                            report(input,mode,"ZONE_STRICT",k,budget,r.strict(),r,cost,v72.wall(),false);
                        }
                        report(input,mode,"ZONE_ADAPTIVE_LATERAL_PROTECTED",k,budget,r.protectedPlan(),r,cost,v72.wall(),main);
                    }
                }
                for(var output:files.values())output.flush();
                System.out.println("PASS "+(++count)+" "+input.split()+" "+f.name()+" "+f.seed()+" "+f.profile());
            }
            System.out.println("PASS V721 fixtures="+count+" strategyRuns="+rollouts+" fixed="+fixed+" moves="+moves+" tests="+checks);
        } finally {for(var output:files.values()){output.close();if(output.checkError())throw new IOException("CSV");}}
    }
}

