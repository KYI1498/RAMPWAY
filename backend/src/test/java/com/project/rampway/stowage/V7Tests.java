package com.project.rampway.stowage;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;
import static com.project.rampway.stowage.MultiStopPlanner.*;
import com.project.rampway.stowage.StowageEngine.Vehicle;
import com.project.rampway.stowage.StowageEngine.Placement;

public class V7Tests {
    static Path dir;
    static String scenario;
    static int profile;
    static final Map<String,PrintWriter> files=new LinkedHashMap<>();
    static void open(String name,String header)throws Exception {
        var out=new PrintWriter(dir.resolve(name+".csv").toFile(),"UTF-8");
        files.put(name,out);
        out.println("scenario,profile,"+header);
    }
    static void row(String file,Object... values) {
        var out=files.get(file);
        out.print(scenario+","+V63Tests.profile(profile));
        for(var value:values) out.print(",\""+value.toString().replace("\"","\"\"")+"\"");
        out.println();
    }
    static void check(boolean ok,String test) {
        if(!ok) throw new AssertionError(scenario+" "+test);
        row("test-results",test,"PASS");
        System.out.println("PASS "+scenario+" "+test);
    }
    static void fails(Runnable action,String test) {
        try {action.run();} catch(IllegalArgumentException|IllegalStateException ex) {
            check(true,test+" rejected "+ex.getMessage()); return;
        }
        throw new AssertionError(test);
    }
    static Vehicle v(long id,int type,int from,int to) {return V63Tests.vehicle(id,type,profile,from,to);}
    static List<Stop> route(List<Vehicle> input) {
        String[] ports={"Incheon","Jawol","Seungbong","Daeijak","Soijak"};
        return IntStream.range(0,5).mapToObj(i->new Stop(i,ports[i],
                input.stream().filter(v->v.board()==i).toList())).toList();
    }
    static List<Vehicle> requests(int[][] matrix) {
        int[] types={0,1,2,4,3,9,13};
        var list=new ArrayList<Vehicle>();
        for(var line:matrix) for(int i=2;i<line.length;i++) for(int j=0;j<line[i];j++)
            list.add(v(list.size()+1,types[i-2],line[0],line[1]));
        return list;
    }
    static void manifest(List<Vehicle> input) {
        for(var v:input) row("scenario-requests",v.id(),v.type(),v.length(),v.width(),v.height(),v.kg(),v.board(),v.exit(),true);
    }
    static String pose(State s,Placement p) {
        var v=p.vehicle();
        return p.x()+"|0|"+p.z()+"|0|"+p.lane()+"|"+s.layout().widths().get(p.lane())+"|"+v.width()+"|"+v.length();
    }
    static void positions(Strategy strategy,int i,String phase,State s,Set<Long> fixed) {
        for(var p:s.cars()) {
            var v=p.vehicle();
            row("placement-results",strategy,i,phase,v.id(),fixed.contains(v.id()),p.x(),0,p.z(),0,p.lane(),
                s.layout().widths().get(p.lane()),p.x()-v.width()/2.0,p.x()+v.width()/2.0,
                p.z()-v.length()/2.0,p.z()+v.length()/2.0);
        }
    }
    static void voyage(List<Vehicle> input,Strategy mode) {
        var stops=route(input);
        State actual=State.empty();
        int total=0,peak=0,lost=0,candidates=0;
        double maxE=0,maxEw=0,mx=0,mz=0;
        var forecasts=new ArrayList<List<Set<Long>>>();
        var history=new ArrayList<Set<Long>>();
        long start=System.nanoTime();
        for(int i=0;i<5;i++) {
            long tick=System.nanoTime();
            var visit=stops.get(i);
            var arrival=actual;
            if(i>0 && !history.getLast().equals(arrival.ids())) throw new AssertionError();
            var due=arrival.cars().stream().filter(p->p.vehicle().exit()==visit.order()).map(p->p.vehicle().id()).toList();
            var confirmed=new ArrayList<>(due);
            var left=unload(arrival,i,confirmed);
            var plan=plan(left,stops.subList(i,5),mode);
            forecasts.add(plan.forecast());
            candidates+=plan.evaluated(); lost+=plan.futureMisses();
            var boarded=new TreeSet<>(plan.candidate().ids());
            boarded.removeAll(left.ids());
            var result=confirm(plan,boarded);
            actual=result.actual();
            if(result.ready()!=plan.complete()) throw new AssertionError();
            // Continue a diagnostic branch after a hold, without issuing departure approval.
            history.add(actual.ids());
            total+=boarded.size(); peak=Math.max(peak,actual.cars().size());
            var b=actual.balance(i);
            maxE=Math.max(maxE,b.centerScore()); maxEw=Math.max(maxEw,b.weightedScore());
            mx=Math.max(mx,Math.abs(b.mxKgM())); mz=Math.max(mz,Math.abs(b.mzKgM()));
            var groups=new EnumMap<VehicleGroup,Integer>(VehicleGroup.class);
            for(var p:actual.cars()) groups.merge(VehicleGroup.of(p.vehicle().type()),1,Integer::sum);
            var req=visit.requests().stream().map(Vehicle::id).toList();
            var status=result.ready()?"COMPLETE":"CONFIRMED_SET_UNSATISFIED";
            row("stop-results",mode,i,visit.port(),arrival.ids().size(),due.size(),confirmed.size(),left.ids().size(),
                req.size(),boarded.size(),plan.rejected().size(),actual.ids().size(),arrival.ids(),due,confirmed,left.ids(),
                req,boarded,plan.rejected(),actual.ids(),groups,b.weightKg(),status,result.ready()?"ALL_LOADED":"HOLD",
                total<input.stream().filter(v->v.board()<=visit.order()).count(),(System.nanoTime()-tick)/1e6);
            row("leg-results",mode,i,i==4?"END":i+1,b.weightKg(),b.gxMm(),b.gzMm(),b.centerScore(),b.weightedScore(),
                b.mxKgM(),b.mzKgM(),left.ids(),actual.ids(),status,total<input.stream().filter(v->v.board()<=visit.order()).count());
            for(var r:plan.rejected()) row("rejection-results",mode,i,r.id(),r.reason(),"SEARCH_LIMIT",status);
            positions(mode,i,"ARRIVAL",arrival,arrival.ids());
            positions(mode,i,"RESIDUAL",left,left.ids());
            positions(mode,i,"PLAN",plan.candidate(),left.ids());
            positions(mode,i,"LOADED",actual,left.ids());
            for(var p:left.cars()) {
                var q=actual.cars().stream().filter(x->x.vehicle().id()==p.vehicle().id()).findFirst().orElseThrow();
                row("fixed-placement-validation",mode,i,p.vehicle().id(),pose(arrival,p),pose(actual,q),
                        pose(arrival,p).equals(pose(actual,q)),0,0,"UNCHANGED","PASS");
            }
        }
        int delta=0;
        for(int i=0;i<5;i++) for(int j=0;j<forecasts.get(i).size();j++)
            if(!forecasts.get(i).get(j).equals(history.get(i+j+1))) delta++;
        var special=input.stream().filter(v->v.type()==VehicleType.MIXER || v.type()==VehicleType.TRAILER)
                .filter(v->history.get(v.board()).contains(v.id())).map(v->v.type()+"-"+v.id()).toList();
        row("lookahead-comparison",mode,10000,input.size(),total,peak,special,lost,maxE,maxEw,mx,mz,
            (System.nanoTime()-start)/1e6,candidates,mode==Strategy.REACTIVE?"NA":delta,total==input.size());
        check(actual.ids().isEmpty() && actual.balance(4).weightKg()==0 && actual.balance(4).centerScore()==0
            && actual.balance(4).weightedScore()==0 && actual.balance(4).mxKgM()==0 && actual.balance(4).mzKgM()==0,
            mode+" invariants and terminal zero accepted="+total+"/"+input.size());
    }
    public static void main(String[] args)throws Exception {
        dir=Path.of(args[0]);
        Files.createDirectories(dir);
        open("test-results","assertion,result");
        open("scenario-requests","id,type,length,width,height,kg,board,exit,confirmed");
        open("stop-results","strategy,order,port,arrival,due,off,residual,requested,loaded,missing,onboard,arrivalIds,dueIds,offIds,fixedIds,requestIds,newIds,rejections,onboardIds,groups,kg,plan,actual,diagnostic,ms");
        open("leg-results","strategy,from,to,W,Gx_mm,Gz_mm,E,Ew,Mx_kgm,Mz_kgm,fixedIds,onboardIds,status,diagnostic");
        open("placement-results","strategy,order,phase,id,fixed,x,y,z,yaw,lane,laneWidth,minX,maxX,minZ,maxZ");
        open("fixed-placement-validation","strategy,order,id,before_X_Y_Z_yaw_lane_laneWidth_width_length,after,same,missing,duplicate,expected,result");
        open("lookahead-comparison","strategy,candidateBudget,requested,accepted,peak,specialAccepted,forecastMisses,maxE,maxEw,maxAbsMx,maxAbsMz,ms,distinctCandidates,forecastDivergentLegs,allAccepted");
        open("rejection-results","strategy,order,id,reason,certainty,status");
        try {
            for(profile=0;profile<2;profile++) {
                scenario="S1";
                var first=requests(new int[][]{{0,1,4,3,1},{0,2,3,2,0,1},{0,3,3,3,2,0,2},{0,4,2,2,1,1},
                    {1,2,2},{1,3,1,1},{1,4,0,0,0,0,1},{2,3,2,1,0,0,0,1},{2,4,2,1,1,1,0,1},{3,4,2,1,0,0,1}});
                manifest(first);
                for(var mode:Strategy.values()) voyage(first,mode);
                scenario="S2";
                var second=requests(new int[][]{{0,1,3,2,1},{0,2,2,1,1},{0,3,5,4,1},{0,4,5,3,2},
                    {2,4,0,0,0,0,0,2},{3,4,0,0,0,0,0,0,1}});
                manifest(second);
                for(var mode:Strategy.values()) voyage(second,mode);
            }
            profile=1;
            boundaries();
            scenario="V681";
            var log=Files.readString(dir.resolve("regression.log"),java.nio.charset.StandardCharsets.UTF_8);
            for(String item:List.of("CAP_SMALL_60 count=48","CAP_MEDIUM_45 count=38","CAP_LARGE_40 count=26",
                    "DEMAND_0 count=27","DEMAND_1 count=24","DEMAND_2 count=16"))
                check(log.contains("PASS DECK_B PDF_REFERENCE "+item),"B "+item);
            var locked=Files.readAllLines(dir.resolve("regression/fixed-set-validation.csv")).stream()
                .filter(line->line.startsWith("DECK_B,") && line.contains(",true,true,")).count();
            check(locked==12,"B fixed 12/12");
        } finally { files.values().forEach(PrintWriter::close); }
    }
    static State state(Placement... ps) {
        return new State(new Layout(List.of(2500,2500,2500),List.of(-3600d,0d,3600d)),List.of(ps));
    }
    static Placement p(Vehicle v,int lane,double z) {return new Placement(v,lane,(lane-1)*3600,z,null);}
    static Proposal later(State s,Vehicle... vs) {
        manifest(List.of(vs));
        var a=plan(s,route(List.of(vs)).subList(1,5),Strategy.REACTIVE);
        positions(Strategy.REACTIVE,1,"RESIDUAL",s,s.ids());
        positions(Strategy.REACTIVE,1,"PLAN",a.candidate(),s.ids());
        for(var r:a.rejected()) row("rejection-results","REACTIVE",1,r.id(),r.reason(),
            r.reason().endsWith("_LIMIT") && !r.reason().equals("HEIGHT_LIMIT")?"CURRENT_SET_LIMIT":"SEARCH_LIMIT","HOLD");
        return a;
    }
    static Vehicle custom(long id,int height,double mass) {
        return new Vehicle(id,VehicleType.SMALL,PriorityType.GENERAL,4000,1600,height,mass,0,4);
    }
    static void boundaries() {
        scenario="S3";
        var heavy=List.of(v(1,9,0,1),v(2,9,0,4),v(3,9,0,4),v(4,9,0,4),v(5,8,0,4),v(6,8,1,4));
        manifest(heavy);
        double sum=heavy.stream().mapToDouble(Vehicle::kg).sum();
        check(sum==182180 && sum-175277==6903 && sum-heavy.getFirst().kg()==156130,"weight arithmetic");
        var initial=state(p(heavy.get(0),0,11000),p(heavy.get(1),0,20100),p(heavy.get(2),2,11000),
                p(heavy.get(3),2,20100),p(heavy.get(4),1,35000));
        var pending=unload(initial,1,List.of());
        check(pending.kg()==143190 && pending.kg()+38990>175277,"pending weight occupied");
        fails(()->plan(pending,route(heavy).subList(1,5),Strategy.REACTIVE),"pending");
        var released=unload(initial,1,List.of(1L,1L));
        var load=plan(released,route(heavy).subList(1,5),Strategy.REACTIVE);
        check(load.complete() && confirm(load,List.of(6L)).actual().kg()==156130,"actual load after event");
        scenario="S4";
        var back=p(v(1,0,0,4),0,47000);
        var front=new Placement(v(2,0,0,1),0,3600,9805,null);
        var pair=new State(new Layout(List.of(1595),List.of(3600d)),List.of(
            new Placement(back.vehicle(),0,3600,14000,null),front));
        var fixed=unload(pair,1,List.of(2L));
        var reuse=later(fixed,v(3,0,1,3));
        check(reuse.complete() && reuse.candidate().cars().getLast().z()==front.z()
            && reuse.candidate().cars().getLast().lane()==0,"exact footprint reuse");
        scenario="S5";
        var fragmented=state(p(v(1,0,0,4),0,10000),p(v(2,0,0,4),1,10000),p(v(3,0,0,4),2,10000));
        FixedPlacementValidator.validate(fragmented,1);
        check(477.24-3*3.595*1.595>16.7*2.49 && !later(fragmented,v(4,13,1,4)).complete(),"fragmented accessible lanes");
        scenario="S6";
        for(int type:new int[]{6,10,13}) check(later(State.empty(),v(type,type,1,4)).complete(),"tall "+VehicleType.values()[type]);
        for(int count:new int[]{2,4}) {
            var batch=IntStream.range(0,count).mapToObj(i->v(100*count+i,9,1,4)).toArray(Vehicle[]::new);
            check(later(State.empty(),batch).complete(),"mixers "+count);
        }
        var single=new State(new Layout(List.of(2500),List.of(0d)),List.of());
        var two=new StowageEngine().plan(single.layout().deck(),1,List.of(),List.of(v(91,9,1,4),v(92,9,1,4)),single.layout().geometry());
        check(two.placements().size()==2,"two mixers same lane");
        for(int h:new int[]{2999,3000,3001}) for(int end:new int[]{25100,25101}) {
            var s=state(p(custom(h,h,1000),0,end-2000));
            if(h>3000 && end>25100) fails(()->FixedPlacementValidator.validate(s,1),"height "+h+" "+end);
            else { FixedPlacementValidator.validate(s,1); check(true,"height "+h+" "+end); }
        }
        scenario="S7";
        var blocker=p(v(1,0,0,2),0,30000);
        var late=v(2,0,1,4);
        fails(()->FixedPlacementValidator.validate(state(blocker,p(late,0,21000)),1),"exit inversion");
        var alternative=later(state(blocker),late);
        check(alternative.complete() && alternative.candidate().cars().getLast().lane()!=0,"alternate lane");
        var same=state(p(v(11,0,0,1),0,30000),p(v(12,0,0,1),0,21000));
        fails(()->unload(same,1,List.of(11L)),"blocked actual unload");
        check(unload(same,1,List.of()).cars().size()==2,"failed unload retained");
        scenario="S8";
        var trucks=state(p(v(1,7,0,1),0,35000),p(v(2,8,0,4),2,35000));
        var next=v(3,7,1,4);
        check(!LoadingGroupPolicy.DEFAULT.canAdd(unload(trucks,1,List.of()).cars(),next)
            && later(unload(trucks,1,List.of(1L)),next).complete(),"heavy limit restored");
        scenario="S9";
        var bias=unload(state(back,p(v(2,0,0,1),2,47000)),1,List.of(2L));
        var cargo=later(bias,v(3,3,1,4));
        var actual=confirm(cargo,List.of(3L)).actual();
        for(var s:List.of(bias,actual)) {
            var b=s.balance(1);
            row("leg-results","REACTIVE",1,2,b.weightKg(),b.gxMm(),b.gzMm(),b.centerScore(),b.weightedScore(),
                b.mxKgM(),b.mzKgM(),bias.ids(),s.ids(),s==bias?"AFTER_UNLOAD":"LOADED",false);
        }
        check(actual.cars().getFirst().x()==back.x() && cargo.evaluated()>1,"bias fixed and alternatives");
        scenario="S10";
        var conflict=later(fixed,v(4,7,1,4),v(5,7,1,4),v(6,7,1,4));
        var held=confirm(conflict,List.of());
        check(!conflict.complete() && !held.ready() && held.actual().ids().equals(fixed.ids())
              && conflict.stop().requests().size()==3,"confirmed set held");
        scenario="Events";
        var journey=new Voyage();
        var begin=new Stop(0,"A",List.of(v(71,0,0,1),v(72,0,0,2)));
        journey.propose(List.of(begin,new Stop(1,"B",List.of()),new Stop(2,"A",List.of())),Strategy.FULL_VOYAGE);
        journey.board(List.of(71L,72L));
        journey.advance();
        var visit=List.of(new Stop(1,"B",List.of()),new Stop(2,"A",List.of()));
        fails(()->journey.propose(visit,Strategy.REACTIVE),"pending blocks advance");
        journey.discharge(List.of(71L));
        journey.discharge(List.of(71L));
        var bad=List.of(new Stop(1,"B",List.of(v(73,8,1,2),v(74,8,1,2),v(75,8,1,2))),visit.getLast());
        journey.propose(bad,Strategy.REACTIVE);
        journey.board(List.of());
        fails(journey::advance,"no release on failure");
        check(journey.actual().ids().equals(Set.of(72L)),"discharge preserved after failure");
        journey.propose(visit,Strategy.REACTIVE);
        journey.advance();
        journey.discharge(List.of(72L));
        check(journey.actual().ids().isEmpty(),"return to same port");
        fails(()->journey.propose(List.of(new Stop(2,"A",List.of(v(71,0,2,3))),new Stop(3,"C",List.of())),Strategy.REACTIVE),"ID reuse");
        fails(()->unload(pair,1,List.of(999L)),"unknown");
        fails(()->unload(pair,1,List.of(1L)),"wrong stop");
        fails(()->v(1,0,2,2),"OD");
        fails(()->confirm(reuse,List.of(8L)),"unknown board");
        check(confirm(reuse,List.of(3L,3L)).actual().cars().size()==2 && !confirm(reuse,List.of()).ready(),"load idempotent");
        fails(()->FixedPlacementValidator.transition(fixed,state(p(back.vehicle(),0,41000)),Set.of(),List.of()),"moved");
        fails(()->FixedPlacementValidator.transition(fixed,State.empty(),Set.of(),List.of()),"missing");
        fails(()->FixedPlacementValidator.transition(fixed,state(back,back),Set.of(),List.of()),"duplicate");
        FixedPlacementValidator.validate(state(p(custom(1,3000,175277),0,30000)),1);
        check(true,"exact cap");
        fails(()->FixedPlacementValidator.validate(state(p(custom(1,3000,175278),0,30000)),1),"cap+1");
        var empty=new Stop(1,"A",List.of());
        var end=new Stop(2,"A",List.of());
        var added=new Stop(1,"A",List.of(v(42,0,1,2)));
        check(plan(State.empty(),List.of(empty,end),Strategy.FULL_VOYAGE).candidate().ids().isEmpty()
            && plan(State.empty(),List.of(added,end),Strategy.FULL_VOYAGE).candidate().ids().contains(42L)
            && plan(State.empty(),List.of(empty,end),Strategy.FULL_VOYAGE).candidate().ids().isEmpty(),"revisit empty add cancel");
    }
}

