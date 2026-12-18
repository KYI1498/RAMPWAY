package com.project.rampway.stowage;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Reproducible simulation fixtures; PDF_REFERENCE weights supplied by the task document. */
public final class V63Tests {
    static final int[][] SPECS = {{3595,1595,1460,1300,1003},{4845,1835,1455,1550,1598},{5460,1900,1495,2000,2258},{8660,2420,2660,10930,10580},{5135,1740,1970,2805,3015},{4855,2310,2915,6520,6520},{11395,2500,3780,16748,16748},{12610,2490,2870,32870,30735},{12630,2495,2980,42500,38990},{8315,2490,3835,20000,26050},{13815,2495,3950,25000,39410},{8990,2490,3200,18000,37800},{11110,3340,4300,20000,38400},{16700,2490,3455,25000,38860},{9835,2490,3195,25865,25865}};
    static final double BUDGET=175277;
    static final PlacementValidator VALIDATOR = new PlacementValidator();
    static int passed=0, failed=0, errors=0;
    static PrintWriter csv;
    static void check(boolean ok,String name) { if(!ok) throw new AssertionError(name); }
    interface Test {void run() throws Exception;}
    static void test(String name,Test t) {
        long start=System.nanoTime();
        try { t.run(); passed++; System.out.println("PASS "+name+" ms="+(System.nanoTime()-start)/1000000); }
        catch(AssertionError e) { failed++; System.out.println("FAIL "+name+" "+e); }
        catch(Exception e) { errors++; System.out.println("ERROR "+name+" "+e); e.printStackTrace(System.out); }
        System.out.flush();
    }
    static StowageEngine.Deck deck(double ratio) {return new StowageEngine.Deck(12175,38670,4500,6000,600,300,BUDGET*ratio,List.of(1835,1835,1835,1835,1835));}
    static StowageEngine.Vehicle vehicle(long id, int type, int profile, int board, int exit) {
        int[] s=SPECS[type]; return new StowageEngine.Vehicle(id,VehicleType.values()[type],id==103?PriorityType.WHITELIST:PriorityType.GENERAL,s[0],s[1],s[2],s[3+profile],board,exit);
    }
    static List<StowageEngine.Vehicle> mixed(int profile) {var a=new ArrayList<StowageEngine.Vehicle>();for(int i=0;i<15;i++)a.add(vehicle(100+i,i,profile,0,1+i%4));return a;}
    static List<StowageEngine.Vehicle> fixed9(int p){var a=mixed(p);return a.stream().filter(v->Set.of(100L,101L,102L,103L,104L,105L,107L,109L,111L).contains(v.id())).toList();}
    static String profile(int p){return p==0?"LEGACY":"PDF_REFERENCE";}
    static DynamicPlanner.Plan baseline(List<StowageEngine.Vehicle> cars,boolean latest,double ratio) {
        var d=new StowageEngine.Deck(12175,38670,4500,6000,600,300,BUDGET*ratio,latest?List.of(2420,3340,3340):List.of(2495,3340,3340));
        long[] ids={107,111,103,102,109,105,101,104,100};
        int[] lanes=latest?new int[]{1,1,2,0,2,0,0,0,2}:new int[]{1,1,2,0,0,2,2,2,0};
        double[] z=latest?new double[]{22605,10935,34040,35530,24867.7,22335,16885,11295,18312.7}:new double[]{22335,10935,34040,35640,24867.7,22335,16885,11295,18312.7};
        var ps=new ArrayList<StowageEngine.Placement>(); for(int i=0;i<ids.length;i++){long id=ids[i];var v=cars.stream().filter(x->x.id()==id).findFirst().orElseThrow();ps.add(new StowageEngine.Placement(v,lanes[i],d.x(lanes[i]),z[i],i+1));}
        double kg=ps.stream().mapToDouble(x->x.vehicle().kg()).sum(),mx=ps.stream().mapToDouble(StowageEngine::moment).sum();
        return new DynamicPlanner.Plan(d,new StowageEngine.Result(List.copyOf(ps),List.of(),kg,mx));
    }
    static void report(String name,int profile,double ratio,List<StowageEngine.Vehicle> input,DynamicPlanner.Plan p,long ms,int stop,List<StowageEngine.Placement> fixed) {
        VALIDATOR.validate(p,stop,fixed,input);
        var r=p.result();var m=BalanceEvaluator.evaluate(p);var d=p.deck();
        double area=r.placements().stream().mapToDouble(x->x.vehicle().length()*(double)x.vehicle().width()/1e6).sum();
        var ids=r.placements().stream().map(x->x.vehicle().id()).sorted().toList();
        System.out.printf(Locale.ROOT,"SCENARIO %s profile=%s seed=N/A ratio=%.2f cap=%.2f input=%d placed=%d rejected=%d kg=%.2f utilization=%.6f area=%.6f lanes=%s ids=%s rejections=%s maxE=%.8f meanE=%.8f time_ms=%d states=N/A%n",name,profile(profile),ratio,d.maxKg(),input.size()+fixed.size(),ids.size(),r.rejected().size(),r.kg(),r.kg()/BUDGET,area/397.75725,d.widths(),ids,r.rejected(),m.voyageBalanceScore(),m.meanBalanceScore(),ms);
        csv.printf(Locale.ROOT,"%s,%s,%.2f,%.2f,%d,%d,%d,%.2f,%.8f,%.8f,%.8f,%.8f,%d,PASS%n",name,profile(profile),ratio,d.maxKg(),input.size()+fixed.size(),ids.size(),r.rejected().size(),r.kg(),r.kg()/BUDGET,area/397.75725,m.voyageBalanceScore(),m.meanBalanceScore(),ms);csv.flush();
        System.out.print("LANES ");for(int i=0;i<d.lanes();i++)System.out.printf(Locale.ROOT,"%d:%.1f ",i,d.x(i));System.out.println();
        for(var x:r.placements())System.out.printf(Locale.ROOT,"VEHICLE id=%d type=%s kg=%.0f board=%d exit=%d lane=%d x=%.1f z=%.1f order=%s%n",x.vehicle().id(),x.vehicle().type(),x.vehicle().kg(),x.vehicle().board(),x.vehicle().exit(),x.lane(),x.x(),x.z(),x.loadingOrder());
        var stops=new TreeSet<Integer>();stops.add(stop);for(var x:r.placements())if(x.vehicle().exit()>stop)stops.add(x.vehicle().exit());
        double independentlyMax=0, independentlySum=0; int independentlyCount=0;
        for(int s:stops){double w=0,mx=0,mz=0;for(var x:r.placements())if(x.vehicle().exit()>s){w+=x.vehicle().kg();mx+=StowageEngine.moment(x);mz+=x.vehicle().kg()*(x.z()-BalancePolicy.targetZ(d))/1000;}
            if(w==0)continue;double gx=mx/w,gz=BalancePolicy.targetZ(d)/1000+mz/w,ex=mx/(w*d.width()/2000),ez=mz/(w*(d.length()-d.maneuver())/2000);
            double score=Math.hypot(ex,ez); independentlyMax=Math.max(independentlyMax,score); independentlySum+=score; independentlyCount++;
            System.out.printf(Locale.ROOT,"SEGMENT stop=%d W=%.2f Gx_m=%.6f Gz_m=%.6f Mx=%.3f Mz=%.3f Ex=%.8f Ez=%.8f E=%.8f%n",s,w,gx,gz,mx,mz,ex,ez,Math.hypot(ex,ez));}
        check(Math.abs(independentlyMax-m.voyageBalanceScore())<1e-12,"independent max score");
        check(Math.abs((independentlyCount==0?0:independentlySum/independentlyCount)-m.meanBalanceScore())<1e-12,"independent mean score");
        var heavy=r.placements().stream().filter(x->x.vehicle().type().prefersCenter()).toList();double hw=heavy.stream().mapToDouble(x->x.vehicle().kg()).sum();
        double avg=heavy.stream().mapToDouble(x->Math.abs(x.x())/1000).average().orElse(0), weighted=hw==0?0:heavy.stream().mapToDouble(x->x.vehicle().kg()*Math.abs(x.x())/1000).sum()/hw;
        double left=0,center=0,right=0;for(var x:r.placements()){if(x.x()<0)left+=x.vehicle().kg();else if(x.x()>0)right+=x.vehicle().kg();else center+=x.vehicle().kg();}
        String centerLane=d.lanes()%2==0?"N/A":String.format(Locale.ROOT,"%.0f",r.placements().stream().filter(x->x.lane()==d.lanes()/2).mapToDouble(x->x.vehicle().kg()).sum());
        System.out.println("CENTER_LANE_KG "+centerLane);
        System.out.printf(Locale.ROOT,"HEAVY mean_m=%.6f weighted_m=%.6f sign_kg=%.0f/%.0f/%.0f maxXnormalized=%.8f maxZ_m=%.6f%n",avg,weighted,left,center,right,m.normalizedWorst(),m.worstLongitudinalOffset());
    }
    static void runPlan(String name,int p,double ratio,List<StowageEngine.Vehicle> input,int expected) {
        long start=System.nanoTime();var result=new DynamicPlanner().initial(deck(ratio),0,input);long ms=(System.nanoTime()-start)/1000000;
        report(name,p,ratio,input,result,ms,0,List.of());
        if(expected>=0)check(result.result().placements().size()==expected,"expected="+expected+" actual="+result.result().placements().size());
    }
    static void fixtures() {
        check(VehicleType.values().length==15,"15 types");
        int[] pdf={1003,1598,2258,10580,3015,6520,16748,30735,38990,26050,39410,37800,38400,38860,25865};
        for(int p=0;p<2;p++)for(int i=0;i<15;i++){var v=mixed(p).get(i);check(v.id()==100+i&&v.type()==VehicleType.values()[i]&&v.kg()==SPECS[i][3+p]&&v.exit()==1+i%4,"fixture "+i);if(p==1)check(v.kg()==pdf[i],"pdf "+i);}
        check(fixed9(0).stream().mapToDouble(x->x.kg()).sum()==95975,"legacy nine");
        check(fixed9(1).stream().mapToDouble(x->x.kg()).sum()==119559,"pdf nine");
    }
    static List<StowageEngine.Vehicle> repeat(int[] counts,int p,boolean sameExit) {var a=new ArrayList<StowageEngine.Vehicle>();for(int type=0;type<counts.length;type++)for(int j=0;j<counts[type];j++){int n=a.size();a.add(vehicle(1000+n,type,p,0,sameExit?4:1+n%4));}return a;}
    static void groups() {
        var policy=LoadingGroupPolicy.DEFAULT;
        int[][] cases={{3,12,1},{3,13,0},{7,2,1},{7,3,0},{9,4,1},{9,5,0},{14,3,1},{14,4,0}};
        for(int[] c:cases){var a=new ArrayList<StowageEngine.Vehicle>();for(int i=0;i<c[1];i++)a.add(vehicle(2000+i,c[0],0,0,4));check(policy.allows(a)==(c[2]==1),"group "+Arrays.toString(c));}
        var heavy=vehicle(1,7,0,0,4);var tank=vehicle(2,14,0,0,4);var tank2=vehicle(3,14,0,0,4);var mixer=vehicle(4,9,0,0,4);
        check(policy.allows(List.of(heavy,tank)),"heavy+tanker");check(!policy.allows(List.of(heavy,tank,tank2)),"heavy+2tank");check(policy.allows(List.of(heavy,mixer)),"heavy+mixer");
    }
    static void empty(){var r=new StowageEngine().plan(deck(1),0,List.of(),List.of());var p=new DynamicPlanner.Plan(deck(1),r);VALIDATOR.validate(p,0,List.of(),List.of());var m=BalanceEvaluator.evaluate(p);check(Double.isFinite(m.voyageBalanceScore())&&m.voyageBalanceScore()==0,"empty");}
    static void stopScenario() {
        var planner=new DynamicPlanner();var initial=new ArrayList<StowageEngine.Vehicle>();for(int i=0;i<10;i++)initial.add(vehicle(3000+i,1,0,0,1+i%4));initial.add(vehicle(3010,7,0,0,1));initial.add(vehicle(3011,8,0,0,4));
        var p=planner.initial(deck(1),0,initial);report("STOP0",0,1,initial,p,0,0,List.of());
        for(int stop=1;stop<=2;stop++){final int s=stop;var fixed=p.result().placements().stream().filter(x->x.vehicle().exit()>s).toList();var arrivals=stop==1?List.of(vehicle(3012,7,0,1,3)):List.of(vehicle(3013,0,0,2,4),vehicle(3014,0,0,2,4));long t=System.nanoTime();p=planner.next(p,stop,fixed,arrivals);report("STOP"+stop,0,1,arrivals,p,(System.nanoTime()-t)/1000000,stop,fixed);}
    }
    public static void main(String[] args) throws Exception {
        csv=new PrintWriter(Files.newBufferedWriter(Path.of(args[0])));csv.println("scenario,profile,cap_ratio,cap_kg,input,placed,rejected,loaded_kg,loaded_budget_ratio,floor_area_ratio,voyage_max,voyage_mean,time_ms,validation");
        test("fixtures",V63Tests::fixtures);test("group policy",V63Tests::groups);test("empty",V63Tests::empty);
        for(int p=0;p<2;p++){final int prof=p;for(int ratio:new int[]{80,85,90,95,100}){final double cap=ratio/100.0;test("mixed "+profile(p)+" "+ratio,()->runPlan("MIXED15",prof,cap,mixed(prof),-1));}}
        for(int p=0;p<2;p++)for(int type=0;type<3;type++)for(int excess=0;excess<=1;excess++){final int pr=p,t=type,n=new int[]{35,30,20}[type]+excess;test("capacity "+profile(p)+" type="+type+" n="+n,()->{int[] c=new int[15];c[t]=n;runPlan("CAP_"+VehicleType.values()[t]+"_"+n,pr,1,repeat(c,pr,true),new int[]{35,30,20}[t]);});}
        for(int p=0;p<2;p++)for(int ratio:new int[]{80,85,90,95,100}){final int pr=p;final double cap=ratio/100.0;test("fixed9 "+profile(p)+" "+ratio,()->{var cars=fixed9(pr);for(boolean latest:new boolean[]{false,true}){var old=baseline(cars,latest,cap);report(latest?"FIXED_LATEST":"FIXED_V61",pr,cap,cars,old,0,0,List.of());}runPlan("FIXED_NEW",pr,cap,cars,9);});}
        int[][] scenarios={{10,12,3,1,1},{8,8,4,1,2,0,0,1},{4,4,2,2,2,0,0,1,0,1},{4,4,2,0,0,0,0,0,1},{4,4,2,0,0,0,0,2},{4,4,2,0,0,0,0,1,1},{1,1,1,1,1,1,1,1,1,1,1,1,1,1,1}};
        for(int i=0;i<scenarios.length;i++)for(int p=0;p<2;p++)for(int ratio:(p==0?new int[]{100}:new int[]{80,100})){final int idx=i,pr=p;final double cap=ratio/100.0;test("demand "+i+" "+profile(p)+" "+ratio,()->runPlan("DEMAND_"+idx,pr,cap,repeat(scenarios[idx],pr,false),-1));}
        test("intermediate stops",V63Tests::stopScenario);
        csv.close();System.out.printf("TOTAL pass=%d fail=%d error=%d%n",passed,failed,errors);if(failed+errors>0)System.exit(1);
    }
}
