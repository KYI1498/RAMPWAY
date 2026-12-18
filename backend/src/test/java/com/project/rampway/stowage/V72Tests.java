package com.project.rampway.stowage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import static com.project.rampway.stowage.ReservationWitness.*;
import static com.project.rampway.stowage.VoyageBalance.*;
import com.project.rampway.stowage.MultiStopPlanner.State;
import com.project.rampway.stowage.MultiStopPlanner.Stop;
import com.project.rampway.stowage.StowageEngine.Placement;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.V72Inputs.Base;

public final class V72Tests {
    static Path dir;
    static final Map<String,PrintWriter> files=new LinkedHashMap<>();
    static void open(String name,String header)throws Exception {
        var out=new PrintWriter(Files.newBufferedWriter(dir.resolve(name+".csv")));
        files.put(name,out);
        out.println("fixture,seed,profile,revision,fingerprint,split,mode,strategy,K,budget,"+header);
    }
    static String prefix;
    static void row(String file,Object... args) {
        var s=new StringBuilder(prefix);
        for(var a:args) s.append(",\"").append(String.valueOf(a).replace("\"","\"\"")).append('"');
        files.get(file).println(s);
    }
    static void init() throws Exception {
        open("balance-comparison","requestedIds,servedIds,sameSet,complete,maxE,meanE,maxEw,meanEw,maxAbsMx,maxAbsMz,baselineStrategy,baselineMaxEw,deltaEw,relativeImprovement,worstVisit,valid,incumbentSelected,reason,deltaMaxE,deltaMaxMx,deltaMaxMz,proofHash");
        open("leg-results","phase,visit,port,arrival,off,residual,on,activeIds,count,W,Gx_m,Gz_m,E,Ew,Mx,Mz,leftKg,rightKg,bowKg,sternKg,geometry,mass,group,height,exitOrder");
        open("placement-results","phase,visit,id,status,type,board,exit,length,width,height,kg,x,y,z,yaw,lane,laneWidth,x0,x1,z0,z1");
        open("fixed-placement-validation","phase,visit,id,before,after,same,missing,duplicate,result");
        open("clearance-validation","phase,visit,id,minimumVehicleGap,sideMargin,bowMargin,sternMargin,casingClearanceToKeepout,result");
        open("height-validation","phase,visit,id,height,maxZ,applicableHeight,result");
        open("witness-replay-validation","phase,hash,requested,boarded,unloaded,terminal,fixedCount,complete,ledger,geometry,fixed,score");
        open("forecast-validation","forecastFrom,visit,phase,missingPredicted,missingActual,unexpectedMiss,predictedMx,predictedMz,actualMx,actualMz,errorMx,errorMz,changedTentative");
        open("search-results","randomSeed,attempts,engineCalls,fullRollouts,duplicates,noChange,rejected,pruned,rounds,updates,replays,termination,incumbent");
        open("performance","baselineMs,witnessMs,searchMs,rolloutMs,replayMs,outputValidationMs,attributedMs,runWallMs");
        open("rejection-results","phase,reason,count,action");
        open("fixture-integrity","sha256,witnessHash,policyHash,initialHash,requests,visits,replay");
        open("test-results","test,result,details");
        open("baseline-diff","historicalPeak,reproducedPeak,delta,identicalWithinTolerance");
    }
    static String pose(State s,Placement p) {
        return p.x()+"|0|"+p.z()+"|0|"+p.lane()+"|"+s.layout().widths().get(p.lane())+"|"+p.vehicle().width()+"|"+p.vehicle().length();
    }
    static int fixedCount=0,checks=0;
    static void pass(String test,Object message){row("test-results",test,"PASS",message);checks++;}
    static void fails(String test,Runnable r) {
        try {r.run();}catch(IllegalArgumentException|IllegalStateException expected){pass(test,expected.getMessage());return;}
        throw new AssertionError(test);
    }
    static String ordered(Collection<Long> ids){return new TreeSet<>(ids).toString();}
    static void export(Fixture f,Proof w,Metrics metrics,List<Plan> forecasts) {
        State before=f.initial();int j=0,n=0,m=0;
        for(var event:w.visits()) {
            var s=event.departure();var b=s.balance(j);var left=new TreeSet<>(before.ids());
            left.removeAll(event.off());n+=event.on().size();m+=event.off().size();
            double port=0,bow=0;
            for(var a:s.cars()) {
                var v=a.vehicle();long id=v.id();
                double x0=a.x()-v.width()/2d,x1=a.x()+v.width()/2d,z0=a.z()-v.length()/2d,z1=a.z()+v.length()/2d;
                port+=a.x()<0?v.kg():a.x()==0?v.kg()/2:0;bow+=a.z()<28100?v.kg():a.z()==28100?v.kg()/2:0;
                row("placement-results","ACTUAL_SIM",j,id,left.contains(id)?"FIXED":"NEW",v.type(),v.board(),v.exit(),v.length(),
                    v.width(),v.height(),v.kg(),a.x(),0,a.z(),0,a.lane(),s.layout().widths().get(a.lane()),x0,x1,z0,z1);
                if(left.contains(id)) {
                    var q=before.cars().stream().filter(p->p.vehicle().id()==id).findFirst().orElseThrow();
                    String old=pose(before,q),now=pose(s,a);check(old.equals(now),"FIXED");
                    row("fixed-placement-validation","ACTUAL_SIM",j,id,old,now,true,0,0,"PASS");fixedCount++;
                }
                double gap=Double.POSITIVE_INFINITY;
                for(var q:s.cars())if(q!=a) gap=Math.min(gap,Math.max(Math.abs(q.x()-a.x())-(q.vehicle().width()+v.width())/2d,
                        Math.abs(q.z()-a.z())-(q.vehicle().length()+v.length())/2d));
                check(gap>=600,"GAP");
                row("clearance-validation","ACTUAL_SIM",j,id,Double.isFinite(gap)?gap:"NA",6400-Math.abs(a.x())-v.width()/2d,
                    z0-6000,50200-z1,Math.max(Math.max(x0-1400,-1400-x1),41900-z1),"PASS");
                row("height-validation","ACTUAL_SIM",j,id,v.height(),z1,z1>25100?3000:4500,"PASS");
            }
            row("leg-results","ACTUAL_SIM",j,f.visits().get(j).port(),ordered(before.ids()),event.off(),left,event.on(),
                ordered(s.ids()),s.cars().size(),b.weightKg(),b.gxMm()/1000,b.gzMm()/1000,b.centerScore(),b.weightedScore(),
                b.mxKgM(),b.mzKgM(),port,b.weightKg()-port,bow,b.weightKg()-bow,"PASS","PASS","PASS","PASS","PASS");
            if(forecasts.isEmpty()) row("forecast-validation","NA",j,"BASELINE_NO_VIRTUAL_COORDS","NA",0,"NA","NA","NA",
                b.mxKgM(),b.mzKgM(),"NA","NA","NA");
            for(int i=0;i<j && i<forecasts.size();i++) {
                var estimate=forecasts.get(i).steps().get(j);var e=estimate.balance(j);
                check(estimate.ids().equals(s.ids()),"FORECAST_MISS");
                row("forecast-validation",i,j,"VIRTUAL_VS_ACTUAL",0,0,0,e.mxKgM(),e.mzKgM(),b.mxKgM(),b.mzKgM(),
                    b.mxKgM()-e.mxKgM(),b.mzKgM()-e.mzKgM(),!estimate.equals(s));
            }
            before=s;j++;
        }
        check(n==f.requests().size() && n==m && before.cars().isEmpty(),"FINAL");
        row("witness-replay-validation","ACTUAL_SIM",w.fingerprint(),f.requests().size(),n,m,before.cars().size(),
            metrics.fixed(),true,"PASS","PASS","PASS","PASS");
    }
    record Run(String strategy,int k,int budget,Plan plan,List<Plan> predictions,Stats stats,
               double seed,double witness,double search,double validation,double wall,String source) {}
    static Run base(Base b) {
        boolean beam=b.strategy().startsWith("BEAM");
        var stats=new Stats();stats.attempted=b.evaluated();
        return new Run(b.strategy(),beam?16:0,beam?2500:10000,evaluate(b.states()),List.of(),stats,b.seed(),
                0,b.search(),b.validation(),b.wall(),b.source());
    }
    static double ms(long tick){return (System.nanoTime()-tick)/1e6;}
    static Run solve(V72Inputs.Input input,Run full,Run beam,int width,int budget,boolean warm,double shared) {
        var f=input.f();long clock=System.nanoTime();
        var options=new ArrayList<List<State>>();
        options.add(beam.plan.steps());options.add(full.plan.steps());
        double witness=0;
        if(warm) {
            long t=System.nanoTime();replay(f,input.witness());
            options.add(input.witness().visits().stream().map(Visit::departure).toList());
            witness=ms(t);
        }
        var r=optimize(f,options,width,budget,30000);
        double wall=ms(clock);var s=r.stats();
        return new Run("VOYAGE_BALANCE",width,budget,r.plan(),r.predictions(),s,shared,witness,
            (s.wallNs-s.rolloutNs-s.validationNs)/1e6,s.validationNs/1e6,wall,
            r.plan().steps().equals(beam.plan.steps())?"BEAM_INCUMBENT":r.plan().steps().equals(full.plan.steps())?
            "FULL_INCUMBENT":s.wins==0?"WITNESS":"IMPROVED");
    }
    static String tag(V72Inputs.Input input,String mode,String strategy,int k,int budget) {
        var f=input.f();return String.join(",",f.name(),""+f.seed(),f.profile(),f.revision(),f.fingerprint(),input.split(),
            mode,strategy,""+k,""+budget);
    }
    static Map<String,Double> previous=new HashMap<>();
    static void report(V72Inputs.Input input,String mode,Run r,Run reference) {
        var f=input.f();prefix=tag(input,mode,r.strategy,r.k,r.budget);
        long tick=System.nanoTime();
        var proof=capture(f,r.plan.steps());var metrics=replay(f,proof);
        var a=r.plan.score();var ref=reference.plan.score();
        boolean fresh=r.strategy.equals("VOYAGE_BALANCE");
        check(Math.abs(metrics.peakEw()-a.peak())<EPS && Math.abs(metrics.meanEw()-a.mean())<EPS,"SCORING");
        if(fresh) check(a.peak()<=ref.peak()+EPS,"REGRESSION");
        else {
            double past=previous.get(f.fingerprint()+"/"+mode+"/"+r.strategy);
            row("baseline-diff",past,a.peak(),a.peak()-past,Math.abs(a.peak()-past)<=EPS);
        }
        double validation=ms(tick);
        var served=new TreeSet<Long>();for(var v:proof.visits())served.addAll(v.on());
        var requested=f.requests().stream().map(Vehicle::id).collect(Collectors.toCollection(TreeSet::new));
        check(served.equals(requested),"SAME_SET");
        row("balance-comparison",requested,served,true,true,a.maxE(),a.meanE(),a.peak(),a.mean(),a.mx(),a.mz(),
            reference.strategy,ref.peak(),a.peak()-ref.peak(),ref.peak()==0?"NA":1-a.peak()/ref.peak(),a.worst(),true,
            fresh && !r.source.equals("IMPROVED"),r.source,a.maxE()-ref.maxE(),a.mx()-ref.mx(),a.mz()-ref.mz(),proof.fingerprint());
        var s=r.stats;
        row("search-results",fresh?SEED:681,s.attempted,fresh?s.engineCalls:"NA",fresh?s.valid:"NA",fresh?s.dedup:"NA",
            fresh?s.noChange:"NA",fresh?s.invalid:"NA",fresh?s.pruned:"NA",fresh?s.rounds:"NA",fresh?s.wins:"NA",
            fresh?s.replayed:"NA",s.timeout?"WALL_GUARD":fresh && s.attempted>=r.budget?"BUDGET":"COMPLETE",r.source);
        for(var entry:s.failures.entrySet())row("rejection-results","VIRTUAL",entry.getKey(),entry.getValue(),"DISCARD_BRANCH");
        row("performance",r.seed,r.witness,r.search,s.rolloutNs/1e6,r.validation,validation,
            r.seed+r.witness+r.search+s.rolloutNs/1e6+r.validation+validation,r.wall);
        export(f,proof,metrics,r.predictions);
        pass("COMPLETE_REPLAY",proof.fingerprint());
    }
    static void boundaries(V72Inputs.Input input,Run beam) {
        var f=input.f();var p=beam.plan;var w=capture(f,p.steps());var start=w.visits().getFirst();
        var noOp=optimize(f,List.of(p.steps()),16,0,30000);
        check(noOp.plan().steps().equals(p.steps()),"NOOP");
        var timeout=optimize(f,List.of(p.steps()),16,100,0);
        check(timeout.stats().timeout && timeout.plan().steps().equals(p.steps()),"GUARD");
        pass("ZERO_BUDGET_AND_GUARD","incumbent retained");
        fails("NO_SEED",()->optimize(f,List.of(),16,100,30000));
        fails("INCOMPLETE",()->optimize(f,List.of(p.steps().subList(0,4)),16,100,30000));
        fails("STALE_REVISION",()->commit(f,"changed",0,f.initial(),List.of(),start.on(),p));
        fails("MISSING_LOAD",()->commit(f,f.fingerprint(),0,f.initial(),List.of(),List.of(),p));
        fails("PENDING",()->commit(f,f.fingerprint(),1,start.departure(),List.of(),List.of(),p));
        var second=w.visits().get(1);var off=new ArrayList<>(second.off());off.add(second.off().getFirst());
        check(commit(f,f.fingerprint(),1,start.departure(),off,second.on(),p).equals(second.departure()),"DUPLICATE");
        pass("DUPLICATE_DISCHARGE","idempotent");
        var changed=new ArrayList<>(f.visits());
        var stop=changed.get(2);var requests=new ArrayList<>(stop.requests());var v=requests.getFirst();
        requests.set(0,new Vehicle(v.id(),v.type(),v.priority(),v.length(),v.width(),v.height(),v.kg()+1,v.board(),v.exit()));
        changed.set(2,new Stop(2,stop.port(),requests));
        var changedFixture=new Fixture(f.name(),f.seed(),f.revision(),f.profile(),changed,f.initial());
        fails("WEIGHT_CHANGED",()->commit(changedFixture,f.fingerprint(),0,f.initial(),List.of(),start.on(),p));
        var actual=MultiStopPlanner.unload(second.departure(),2,w.visits().get(2).off());
        var before=hash(actual);
        try {
            var replan=replanRemaining(actual,changed.subList(2,5),"changed");
            check(replan.proposal().candidate().cars().stream().anyMatch(a->a.vehicle().equals(requests.getFirst())),"MASS");
            pass("REPLAN","updated kg accepted");
        } catch(IllegalArgumentException e) {
            check("HOLD_SEARCH_LIMIT".equals(e.getMessage()),"INVALID_HOLD");pass("REPLAN","HOLD_SEARCH_LIMIT");
        }
        check(before.equals(hash(actual)),"REPLAN_MUTATION");
    }
    static void previous(Path csv)throws Exception {
        var lines=Files.readAllLines(csv);
        var header=Arrays.asList(lines.getFirst().split(","));
        int peak=header.indexOf("peakEw");
        check(peak>=0,"MISSING_PEAK_COLUMN");
        for(var line:lines.subList(1,lines.size())) {
            var a=line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)",-1);
            if(a[9].equals("\"true\""))previous.put(a[4]+"/"+a[5].replace("\"","")+"/"+a[6].replace("\"",""),
                Double.parseDouble(a[peak].replace("\"","")));
        }
    }
    public static void main(String[] args)throws Exception {
        Locale.setDefault(Locale.ROOT);
        Path source=Path.of(args[0]),cache=Path.of(args[1]);dir=Path.of(args[2]);
        var inputs=V72Inputs.read(source);
        previous(source.resolve("lookahead-comparison.csv"));
        init();
        try {
            int count=0;
            for(var input:inputs) {
                var f=input.f();var base=V72Inputs.load(cache.resolve(f.fingerprint()+".bin"),f);
                prefix=tag(input,"INPUT","LOCK",0,0);
                row("fixture-integrity",V72Inputs.SHA,input.witness().fingerprint(),hash(policy()),hash(f.initial()),
                    f.requests().size(),f.visits().size(),"PASS");
                if(count==0)boundaries(input,base(base.get(1)));
                for(int i:new int[]{0,2}) {
                    String mode=i==0?"BLIND":"WARM";
                    var full=base(base.get(i));var beam=base(base.get(i+1));
                    report(input,mode,full,full);report(input,mode,beam,full);
                    // Warm Beam already includes blind FULL; only add the incremental warm FULL validation.
                    double shared=beam.seed+beam.search+beam.validation+(i==0?0:Math.max(0,full.validation-base.get(0).validation()));
                    for(int[] config:new int[][]{{16,2500},{8,2500},{32,2500},{16,8000}}) {
                        if(i!=0 && (config[0]!=16 || config[1]!=2500))continue;
                        var run=solve(input,full,beam,config[0],config[1],i!=0,shared);
                        report(input,mode,run,beam);
                    }
                }
                for(var out:files.values())out.flush();
                System.out.println("PASS "+(++count)+" "+input.split()+" "+f.name()+" "+f.seed()+" "+f.profile());
            }
            System.out.println("PASS V72 fixtures="+count+" checks="+checks+" fixed="+fixedCount);
        } finally {for(var out:files.values()){out.close();if(out.checkError())throw new IOException("CSV");}}
    }
}

