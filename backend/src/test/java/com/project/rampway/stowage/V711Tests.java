package com.project.rampway.stowage;

import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.util.stream.*;
import static com.project.rampway.stowage.ReservationWitness.*;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import static com.project.rampway.stowage.V711Comparison.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;

public final class V711Tests {
    static Path dir;
    static Map<String,PrintWriter> outputs=new LinkedHashMap<>();
    static final Map<String,Set<String>> signatures=new HashMap<>();
    static final Map<String,String> pairs=new HashMap<>();
    static int approved,unknown,exceptions,checks;
    static final String[] goals={"original","25-40%","40-60%","60%+","truck mix","heavy group",
        "two mixers at 2","trailer at 3","70-95% mass","asymmetric","mixed reuse"};
    static void open(String key,String fields)throws Exception {
        var w=new PrintWriter(dir.resolve(key+".csv").toFile(),"UTF-8");
        w.println("fixture,seed,profile,revision,fingerprint,"+fields);
        outputs.put(key,w);
    }
    static void init()throws Exception {
        open("scenario-manifest","class,split,generator,requests,goal,peakAreaRatio,paddedAreaRatio,peakCount,peakKg,peakMassRatio,proof,witnessHash,reason,policyHash,initialHash");
        open("scenario-requests","id,type,length,width,height,kg,board,from,exit,to,status");
        open("scenario-generation","generator,attempt,limit,expanded,beforeHash,afterHash,changedIds,proposedIds,result,reason,draftMs,precheckMs,generationMs,replayMs");
        open("scenario-leg-precheck","visit,port,activeIds,count,kg,cap,groups,limits,areaM2,tallAreaM2,necessary,result");
        open("feasibility-witness","hash,visit,id,phase,x,y,z,yaw,lane,laneWidth,x0,x1,z0,z1,board,exit,kg,layoutWidths,centers");
        open("witness-replay-validation","hash,visit,arrival,off,fixed,on,departure,arrivalN,offN,fixedN,onN,departureN,geometry,height,group,kg,order,access,ledger,fixedResult,status,widths,centers");
        open("scenario-feasibility-summary","class,requests,loaded,unloaded,complete,scope,witnessHash");
        open("lookahead-comparison","mode,strategy,budget,expanded,complete,hold,unplacedAtHold,unservedIds,committed,source,maxE,peakEw,meanEw,maxAbsMx,maxAbsMz,worst,searchMs,totalMs,witnessHash,selectedHash");
        open("leg-results","phase,mode,strategy,visit,kg,Gx_m,Gz_m,E,Ew,Mx,Mz,leftKg,rightKg,bowKg,sternKg,ids");
        open("fixed-placement-validation","phase,mode,strategy,visit,id,before,after,same,missing,duplicate,status");
        open("rejection-results","phase,mode,strategy,visit,ids,reason,classification");
        open("performance","mode,strategy,draftMs,precheckMs,generationMs,certificationMs,seedMs,searchMs,validationMs,attributedMs,fixtureEvaluationWallMs");
        open("test-results","test,result,details");
    }
    record Case(Fixture f,Proof witness,String fp,String wh,double draft,double pre,double generation,double validation) {}
    static Case c;
    static void row(String name,Object... values) {
        var f=c.f;
        var s=new StringBuilder(f.name()+","+f.seed()+","+f.profile()+","+f.revision()+","+c.fp);
        for(var x:values) s.append(",\"").append(String.valueOf(x).replace("\"","\"\"")).append('"');
        outputs.get(name).println(s);
    }
    static void pass(String test,String info){row("test-results",test,"PASS",info);checks++;}
    static void fails(String name,Runnable action) {
        try{action.run();}catch(IllegalArgumentException|IllegalStateException expected){pass(name,expected.getMessage());return;}
        throw new AssertionError(name);
    }
    static List<Long> ids(List<Vehicle> cars){return cars.stream().map(Vehicle::id).sorted().toList();}
    static double area(List<Vehicle> cars,int pad) {
        return cars.stream().mapToDouble(v->(v.width()+pad)*(v.length()+pad)/1e6).sum();
    }
    static String pose(State state,Placement p) {
        return p.x()+"|0|"+p.z()+"|0|"+p.lane()+"|"+state.layout().widths().get(p.lane())+"|"+p.vehicle().width()+"|"+p.vehicle().length();
    }
    static void legs(Proof w,String mode,String strategy,boolean original) {
        State prev=c.f.initial();
        String stage=original?"VIRTUAL_WITNESS":"ACTUAL_SIM";
        int i=0;
        for(var visit:w.visits()) {
            var s=visit.departure();
            var off=new HashSet<>(visit.off());var on=new HashSet<>(visit.on());
            var retained=new TreeSet<>(prev.ids());retained.removeAll(off);
            if(original) row("witness-replay-validation",c.wh,i,prev.ids(),visit.off(),retained,visit.on(),s.ids(),
                prev.ids().size(),off.size(),retained.size(),on.size(),s.ids().size(),"PASS","PASS","PASS","PASS","PASS","PASS","PASS","PASS","PASS",
                s.layout().widths(),s.layout().centers());
            double left=0,bow=0;
            for(var p:s.cars()) {
                var v=p.vehicle();
                if(p.x()<0)left+=v.kg();else if(p.x()==0)left+=v.kg()/2;
                if(p.z()<28100)bow+=v.kg();else if(p.z()==28100)bow+=v.kg()/2;
                if(original) row("feasibility-witness",c.wh,i,v.id(),on.contains(v.id())?"NEW":"FIXED",
                    p.x(),0,p.z(),0,p.lane(),s.layout().widths().get(p.lane()),p.x()-v.width()/2d,p.x()+v.width()/2d,
                    p.z()-v.length()/2d,p.z()+v.length()/2d,v.board(),v.exit(),v.kg(),s.layout().widths(),s.layout().centers());
                if(retained.contains(v.id())) {
                    var q=prev.cars().stream().filter(x->x.vehicle().id()==v.id()).findFirst().orElseThrow();
                    String before=pose(prev,q),after=pose(s,p);
                    check(before.equals(after),"FIXED");
                    row("fixed-placement-validation",stage,mode,strategy,i,v.id(),before,after,true,0,0,"PASS");
                }
            }
            var b=s.balance(i);
            row("leg-results",stage,mode,strategy,i,b.weightKg(),b.gxMm()/1000,b.gzMm()/1000,b.centerScore(),b.weightedScore(),
                    b.mxKgM(),b.mzKgM(),left,b.weightKg()-left,bow,b.weightKg()-bow,new TreeSet<>(s.ids()));
            prev=s;i++;
        }
    }
    static Case certify(int kind,int seed,int profile)throws Exception {
        var g=new V711Fixtures(kind,seed,profile);
        long tick=System.nanoTime();
        var f=g.draft(dir.resolve("regression/baseline"));
        var cars=f.requests();
        double draft=elapsed(tick);
        String fp=f.fingerprint();
        c=new Case(f,null,fp,"",draft,0,0,0);
        tick=System.nanoTime();
        String signature=hash(cars.stream().map(v->List.of(v.id(),v.type(),v.board(),v.exit(),v.length(),v.width(),v.height())).toList());
        String key=f.name()+"/"+seed;
        if(profile==0) {
            check(signatures.computeIfAbsent(f.name(),x->new HashSet<>()).add(signature),"REPEATED_SEED "+key);
            pairs.put(key,signature);
        } else check(signature.equals(pairs.get(key)),"PROFILE_DRIFT");
        boolean valid=true;
        double peak=0,padded=0,mass=0;
        int count=0;
        for(var stop:f.visits()) {
            int i=stop.order();
            var active=cars.stream().filter(v->v.board()<=i && i<v.exit()).toList();
            var tall=active.stream().filter(v->v.height()>3000).toList();
            var groups=new EnumMap<VehicleGroup,Integer>(VehicleGroup.class);
            for(var v:active) groups.merge(VehicleGroup.of(v.type()),1,Integer::sum);
            double kg=active.stream().mapToDouble(Vehicle::kg).sum();
            boolean ok=kg<=175277 && LoadingGroupPolicy.DEFAULT.allows(active) && area(active,0)<=477.24
                && area(tall,0)<=214.6 && tall.stream().allMatch(v->v.length()<=18500)
                && active.stream().allMatch(v->v.height()<=4500 && v.width()<=11600 && v.length()<=43000);
            if(kind<0 && i==2) ok=false; // capacity proof reproduced by V71Tests.bound
            valid&=ok;
            row("scenario-leg-precheck",i,stop.port(),ids(active),active.size(),kg,175277,groups,LoadingGroupPolicy.DEFAULT,
                    area(active,0),area(tall,0),"MASS_GROUP_HEIGHT_AREA_AND_ARCHIVED_BOUND",ok?"PASS":"FAIL");
            peak=Math.max(peak,area(active,0)/477.24);padded=Math.max(padded,area(active,600)/477.24);
            count=Math.max(count,active.size());mass=Math.max(mass,kg);
        }
        double pre=elapsed(tick);
        tick=System.nanoTime();
        List<State> states=valid?g.oracle(f):List.of();
        double generation=elapsed(tick);
        tick=System.nanoTime();
        Proof proof=null;
        String status=valid?"UNKNOWN":"EXCEPTION",why=valid?"SEARCH_EXHAUSTED":"NECESSARY_CONDITION";
        if(kind<0) why="INFEASIBLE_FULL_SET_STRAIGHT_LANES";
        if(!states.isEmpty()) {
            proof=capture(f,states);
            replay(f,proof);
            check(cars.stream().anyMatch(v->v.board()==0 && v.exit()==4)
               && cars.stream().anyMatch(v->v.board()>0) && cars.stream().anyMatch(v->v.exit()<4),"TRAFFIC");
            status="NORMAL";why="REPLAY_PASS";
        }
        double validation=elapsed(tick);
        c=new Case(f,proof,fp,proof==null?"":proof.fingerprint(),draft,pre,generation,validation);
        var goal=kind<0?"capacity failure":goals[kind];
        row("scenario-manifest",status,kind<=0?"ORIGINAL":seed==91704?"HOLDOUT":"DEV",g.method,cars.size(),goal,
                peak,padded,count,mass,mass/175277,proof==null?"NO_WITNESS":"PASS",c.wh,why,hash(policy()),hash(f.initial()));
        row("scenario-generation",g.method,1,kind==0?"V7_10000_PER_STOP":g.method.equals("DEMAND")?V711Fixtures.LIMIT:"DIRECT",
                g.attempts,fp,f.fingerprint(),"[]",ids(cars),status,why,draft,pre,generation,validation);
        for(var v:cars) row("scenario-requests",v.id(),v.type(),v.length(),v.width(),v.height(),v.kg(),v.board(),
                f.visits().get(v.board()).port(),v.exit(),f.visits().get(v.exit()).port(),proof==null?"PROPOSED":"CONFIRMED");
        row("scenario-feasibility-summary",status,cars.size(),proof==null?0:proof.visits().stream().mapToInt(v->v.on().size()).sum(),
                proof==null?0:proof.visits().stream().mapToInt(v->v.off().size()).sum(),proof!=null,why,c.wh);
        if(proof==null) {
            if(valid) unknown++;else exceptions++;
            row("rejection-results","CERTIFICATION","NONE",g.method,kind<0?2:"NA",ids(cars),why,status);
            pass("EXCLUDED",why);
        } else {
            approved++;legs(proof,"CERTIFY",g.method,true);pass("REPLAY",c.wh);
        }
        return c;
    }
    static void testTampering(Case x) {
        c=x; var f=c.f;var w=c.witness;
        var changed=new Fixture(f.name(),f.seed(),"stale",f.profile(),f.visits(),f.initial());
        fails("revision",()->replay(changed,w));
        var visits=new ArrayList<>(w.visits());
        var first=visits.getFirst();
        visits.set(0,new Visit(first.off(),List.of(),first.departure()));
        fails("missing load",()->replay(f,new Proof(c.fp,visits)));
        visits.set(0,first);
        var second=visits.get(1);
        var off=new ArrayList<>(second.off());off.add(second.off().getFirst());
        visits.set(1,new Visit(off,second.on(),second.departure()));
        fails("duplicate discharge",()->replay(f,new Proof(c.fp,visits)));
        var ps=new ArrayList<>(second.departure().cars());
        var p=ps.getFirst();ps.set(0,new Placement(p.vehicle(),p.lane(),p.x(),p.z()-1,p.loadingOrder()));
        visits.set(1,new Visit(second.off(),second.on(),new State(second.departure().layout(),ps)));
        fails("moved residual",()->replay(f,new Proof(c.fp,visits)));
        fails("partial",()->replay(f,new Proof(c.fp,w.visits().subList(0,4))));
    }
    static void evaluate(Case x) {
        c=x;var f=c.f;
        long tic=System.nanoTime();
        var trials=compare(f,c.witness);
        double wall=elapsed(tic);
        int n=0,wins=0;
        for(var t:trials) {
            String mode=n++<4?"BLIND":"WARM";
            var w=capture(f,t.states());
            var served=new TreeSet<Long>();
            for(var event:w.visits()) served.addAll(event.on());
            var missing=new TreeSet<>(ids(f.requests()));missing.removeAll(served);
            check(t.success()==missing.isEmpty() && (t.success() || mode.equals("BLIND")),"STATUS");
            var m=t.metrics();
            if(t.success()) {
                check(replay(f,w).equals(m),"METRICS");wins++;
            } else row("rejection-results","HOLD",mode,t.strategy(),t.hold(),t.rejected(),"CONFIRMED_SET_UNSATISFIED","SEARCH_LIMIT");
            legs(w,mode,t.strategy(),false);
            double total=t.seedMs()+t.searchMs()+t.validationMs();
            row("lookahead-comparison",mode,t.strategy(),t.strategy().startsWith("BEAM")?"K16/2500":"10000/visit",t.evaluations(),
                t.success(),t.hold(),t.rejected(),missing,served.size(),t.source(),m==null?"":m.maxE(),m==null?"":m.peakEw(),
                m==null?"":m.meanEw(),m==null?"":m.maxMx(),m==null?"":m.maxMz(),m==null?"":m.worst(),
                t.searchMs(),total,c.wh,t.success()?w.fingerprint():"");
            row("performance",mode,t.strategy(),c.draft,c.pre,c.generation,c.validation,t.seedMs(),t.searchMs(),t.validationMs(),total,wall);
            pass("STATUS "+mode+" "+t.strategy(),t.success()?"COMPLETE":"HOLD");
        }
        check(f.fingerprint().equals(c.fp) && c.wh.equals(c.witness.fingerprint()),"MUTATED");
        System.out.println("PASS "+f.name()+" "+f.seed()+" "+f.profile()+" completed="+wins+"/8");
        outputs.values().forEach(PrintWriter::flush);
    }
    public static void main(String[] args)throws Exception {
        Locale.setDefault(Locale.ROOT);dir=Path.of(args[0]);init();
        try {
            var prior=dir.resolve("regression");
            var proof=Files.readAllLines(prior.resolve("capacity-proof.csv"));
            check(proof.size()==3 && proof.stream().skip(1).allMatch(s->s.contains("INFEASIBLE_FULL_SET_STRAIGHT_LANES")
                && s.contains("164430") && s.contains("164300") && s.contains("12095")),"UNVERIFIED_BOUND");
            Files.copy(prior.resolve("capacity-proof.csv"),dir.resolve("capacity-proof.csv"),StandardCopyOption.REPLACE_EXISTING);
            var cases=new ArrayList<Case>();
            for(int i=-1;i<=10;i++) for(int seed:i<=0?new int[]{681}:V711Fixtures.SEEDS) for(int pr=0;pr<=1;pr++) {
                var x=certify(i,seed,pr);
                if(x.witness!=null) cases.add(x);
            }
            System.out.println("NORMAL="+approved+" UNKNOWN="+unknown+" EXCEPTION="+exceptions);
            testTampering(cases.stream().filter(x->x.f.name().equals("NORMAL_01")).findFirst().orElseThrow());
            outputs.values().forEach(PrintWriter::flush);
            for(var x:cases) evaluate(x);
            System.out.println("PASS V711 checks="+checks+" certified="+approved+" evaluated="+cases.size()*8);
        } finally {for(var out:outputs.values()){out.close();if(out.checkError()) throw new IOException("CSV");}}
    }
}

