package com.project.rampway.stowage;

import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;

/** Identical 600 mm comparisons and cumulative V6.7 engine-call budgets. */
public final class V68Experiment {
    static final int[] LENGTHS={0,5000,7000};
    static final List<String> CORE=List.of("CAP_SMALL_36","CAP_MEDIUM_31","CAP_LARGE_21","DEMAND_0","DEMAND_1","DEMAND_2");
    static final List<String> EXTRA=List.of("CAP_SMALL_35","CAP_MEDIUM_30","CAP_LARGE_20","MIXED15","DEMAND_3","DEMAND_4","DEMAND_5","DEMAND_6");
    static PrintWriter summary,budgets,positions,lanes,legs,clearance;
    static int cases, checked;
    static boolean heightEnabled;
    static long wallStart;
    static String q(Object o){return "\""+o.toString().replace("\"","\"\"")+"\"";}
    static String layout(int n){return n==0?"OPEN":"CASING_L"+n;}
    static String ids(CasingPlanner.LayoutPlan p){return p.plan().result().placements().stream().map(v->v.vehicle().id()).sorted().map(String::valueOf).collect(Collectors.joining("|"));}
    static RecoveryPlanner planner(){return new RecoveryPlanner(LoadingGroupPolicy.DEFAULT,V63Tests.BUDGET);}
    static String key(String name,int profile,int length,String mode,String strategy,String phase,String objective){return String.join("/",name,V63Tests.profile(profile),layout(length),mode,strategy,phase,objective);}
    static void write(String name,int profile,int length,double cap,String mode,String phase,PlacementStrategy strategy,BalanceObjective objective,RecoveryPlanner.Stage stage,RecoveryPlanner.Stage prev,List<StowageEngine.Vehicle> input,boolean budgetRow) {
        double wallMs=(System.nanoTime()-wallStart)/1e6;
        var lp=stage.best();
        if(lp==null){if(budgetRow)budgets.printf("%s,%s,%s,%.2f,%s,%s,%s,%s,%d,%d,%d,0,\"\",%s,%s,N/A,N/A,N/A,N/A,NOT_VALIDATED,%.3f,%.3f,%.3f,%s,%.3f,%.3f%n",name,V63Tests.profile(profile),layout(length),cap,mode,phase,strategy,objective,stage.budget(),stage.evaluated(),stage.evaluated()-(prev==null?0:prev.evaluated()),stage.seedStatus(),stage.status(),stage.setupNanos()/1e6,stage.stageNanos()/1e6,stage.cumulativeNanos()/1e6,stage.limitReached(),stage.validationNanos()/1e6,wallMs);return;}
        new PlacementValidator().validate(lp.plan(),0,List.of(),input,lp.geometry());
        var p=lp.plan();var m=MassWeightedBalanceEvaluator.evaluate(p,V63Tests.BUDGET,0);var ps=p.result().placements();
        if(prev!=null && prev.best()!=null) {
            var old=prev.best();
            if(ps.size()<old.plan().result().placements().size())throw new AssertionError("incumbent count regressed");
            if(ids(lp).equals(ids(old))) {var om=MassWeightedBalanceEvaluator.evaluate(old.plan(),V63Tests.BUDGET,0);
                double now=objective==BalanceObjective.CENTER_OFFSET?m.centerMax():m.weightedMax(),before=objective==BalanceObjective.CENTER_OFFSET?om.centerMax():om.weightedMax();
                if(now>before+1e-10)throw new AssertionError("incumbent score regressed");}
        }
        if(budgetRow) budgets.printf(Locale.ROOT,"%s,%s,%s,%.2f,%s,%s,%s,%s,%d,%d,%d,%d,%s,%s,%s,%.12f,%.12f,%.3f,%.3f,PASS,%.3f,%.3f,%.3f,%s,%.3f,%.3f%n",name,V63Tests.profile(profile),layout(length),cap,mode,phase,strategy,objective,stage.budget(),stage.evaluated(),stage.evaluated()-(prev==null?0:prev.evaluated()),ps.size(),q(ids(lp)),stage.seedStatus(),stage.status(),m.centerMax(),m.weightedMax(),m.maxAbsMx(),m.maxAbsMz(),stage.setupNanos()/1e6,stage.stageNanos()/1e6,stage.cumulativeNanos()/1e6,stage.limitReached(),stage.validationNanos()/1e6,wallMs);
        if(budgetRow && stage.budget()!=10000)return;
        var d=p.deck(); double area=ps.stream().mapToDouble(v->v.vehicle().length()*(double)v.vehicle().width()/1e6).sum();
        double zone=lp.geometry().noParkingUnionArea(d), geom=345.38325-(length==0?0:2.8*(38070-(38370-length-1000))/1000.0);
        String rejection=p.result().rejected().stream().map(x->x.id()+":"+x.reason()).collect(Collectors.joining("|"));
        String k=key(name,profile,length,mode,strategy.toString(),phase,objective.toString())+"/cap="+String.format(Locale.ROOT,"%.2f",cap);
        summary.printf(Locale.ROOT,"%s,%s,%.2f,%s,600,FRONT_AND_REAR_600,%s,%s,%s,%s,%d,%d,%s,%s,%.3f,397.75725,%.5f,%.5f,%.5f,%.5f,%.12f,%.12f,%.12f,%.12f,%.3f,%d,%.3f,%d,%d,%d,%s,%s,%.3f,%.3f,PASS,STRAIGHT_LANE_ONLY,%.3f,%.3f%n",name,V63Tests.profile(profile),cap,layout(length),mode,phase,strategy,objective,input.size(),ps.size(),q(ids(lp)),q(rejection),p.result().kg(),zone,397.75725-zone,geom,area,m.centerMax(),m.centerMean(),m.weightedMax(),m.weightedMean(),m.maxAbsMx(),m.maxAbsMxStop(),m.maxAbsMz(),m.maxAbsMzStop(),stage.budget(),stage.evaluated(),stage.seedStatus(),stage.status(),stage.setupNanos()/1e6,stage.cumulativeNanos()/1e6,stage.validationNanos()/1e6,wallMs);
        V67Matrix.auditTo(clearance,k,lp);
        for(var x:ps){var v=x.vehicle();positions.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%.2f,%d,%s,%.3f,%d,%d,%d,%d,%d,%d,%.6f,%.6f,%s%n",name,V63Tests.profile(profile),layout(length),mode,phase,strategy,objective,cap,v.id(),v.type(),v.kg(),v.length(),v.width(),v.height(),v.board(),v.exit(),x.lane(),x.x(),x.z(),x.loadingOrder());}
        for(int i=0;i<d.lanes();i++){double x=lp.geometry().laneCenters().get(i);lanes.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%.2f,%d,%.6f,%.3f,%.3f%n",name,V63Tests.profile(profile),layout(length),mode,phase,strategy,objective,cap,i,x,d.laneWidth(i),lp.geometry().accessibleEnd(d,x,d.laneWidth(i)));}
        for(var x:m.segments())legs.printf(Locale.ROOT,"%s,%s,%s,%s,%s,%s,%s,%.2f,%d,%d,%.3f,%.6f,%.6f,%.12f,%.12f,%.12f,%.3f,%.3f,%.12f%n",name,V63Tests.profile(profile),layout(length),mode,phase,strategy,objective,cap,x.stop(),x.activeCount(),x.weightKg(),x.gxMm(),x.gzMm(),x.ex(),x.ez(),x.centerScore(),x.mxKgM(),x.mzKgM(),x.weightedScore());
        checked++;
    }
    static RecoveryPlanner.Session session(String name,int profile,int length,double cap,PlacementStrategy strategy,BalanceObjective objective,RecoveryPlanner.Seed seed){
        wallStart=System.nanoTime();var d=V671Layout.deck(V63Tests.BUDGET*cap,List.of(1835,1835,1835));return planner().begin(d,0,V67Archive.requested(name,profile),V671Layout.casing(d,length),strategy,objective,false,seed,heightEnabled ? V68Layout.stern(d) : V68Layout.heightOff());
    }
    static void fixed(String name,int profile,int length,RecoveryPlanner.Session admission,RecoveryPlanner.Stage selected) {
        String selectedIds=ids(selected.best());
        for(var objective:BalanceObjective.values()){
            wallStart=System.nanoTime();var s=admission.lockSelected(objective);var result=s.advance(450);
            if(result.best()==null || !ids(result.best()).equals(selectedIds))throw new AssertionError("fixed set changed");
            var accepted=selected.best().plan().result().placements().stream().map(StowageEngine.Placement::vehicle).toList();
            write(name,profile,length,1,"LOCKED","FIXED_SET",PlacementStrategy.AUTO,objective,result,null,accepted,false);
        }
    }
    public static void main(String[] args)throws Exception {
        Path out=Path.of(args[0]); heightEnabled=Boolean.parseBoolean(args[1]); Files.createDirectories(out);
        try(var a=new PrintWriter(Files.newBufferedWriter(out.resolve("test-results.csv")));var b=new PrintWriter(Files.newBufferedWriter(out.resolve("search-budget-results.csv")));var c=new PrintWriter(Files.newBufferedWriter(out.resolve("placement-results.csv")));var d=new PrintWriter(Files.newBufferedWriter(out.resolve("lane-results.csv")));var e=new PrintWriter(Files.newBufferedWriter(out.resolve("leg-results.csv")));var f=new PrintWriter(Files.newBufferedWriter(out.resolve("clearance-validation.csv")))){
            summary=a;budgets=b;positions=c;lanes=d;legs=e;clearance=f;
            summary.println("scenario,profile,cap_ratio,layout_id,wall_gap_mm,longitudinal_policy,mode,phase,strategy,objective,input_count,placed_count,placed_ids,rejections,loaded_kg,nominal_area_m2,obstacle_union_area_m2,nominal_without_casing_m2,geometric_area_m2,vehicle_area_m2,E_max,E_mean,Ew_max,Ew_mean,max_abs_Mx_kgm,max_Mx_stop,max_abs_Mz_kgm,max_Mz_stop,budget,engine_calls,seed_status,termination,setup_ms,search_ms,validation,path_validation,validation_ms,wall_total_ms");
            budgets.println("scenario,profile,layout_id,cap_ratio,mode,phase,strategy,objective,target_budget,engine_calls,stage_calls,placed_count,placed_ids,seed_status,termination,E_max,Ew_max,max_abs_Mx_kgm,max_abs_Mz_kgm,validation,setup_ms,stage_ms,cumulative_ms,limit_reached,validation_ms,wall_total_ms");
            positions.println("scenario,profile,layout_id,mode,phase,strategy,objective,cap_ratio,vehicle_id,type,kg,length_mm,width_mm,height_mm,board,exit,lane,x_mm,z_mm,loading_order");
            lanes.println("scenario,profile,layout_id,mode,phase,strategy,objective,cap_ratio,lane,x_mm,width_mm,accessible_z_end_mm");
            legs.println("scenario,profile,layout_id,mode,phase,strategy,objective,cap_ratio,stop_order,active_count,W_kg,Gx_mm,Gz_mm,Ex,Ez,E,Mx_kgm,Mz_kgm,Ew");
            clearance.println("case_key,vehicle_id,relation,actual_mm,required_mm,status,note");
            for(int profile=0;profile<2;profile++)for(String name:CORE){
                var cold=new HashMap<Integer,RecoveryPlanner.Seed>();
                for(int length:LENGTHS){var input=V67Archive.requested(name,profile);var session=session(name,profile,length,1,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,null);RecoveryPlanner.Stage prev=null;
                    for(int budget:new int[]{450,1000,3000,10000}){var stage=session.advance(budget);write(name,profile,length,1,"SEARCH_ONLY","ADMISSION",PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,stage,prev,input,true);prev=stage;}
                    cold.put(length,new RecoveryPlanner.Seed(prev.best(),input,LoadingGroupPolicy.DEFAULT));fixed(name,profile,length,session,prev);
                }
                for(int length:LENGTHS){var input=V67Archive.requested(name,profile);var prior=cold.get(length==7000?5000:7000);var session=session(name,profile,length,1,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,prior);RecoveryPlanner.Stage prev=null;
                    for(int budget:new int[]{450,1000,3000,10000}){var stage=session.advance(budget);write(name,profile,length,1,"CROSS_LAYOUT_SEED","ADMISSION",PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,stage,prev,input,true);prev=stage;}}
                cases++;System.out.println("PASS core "+V63Tests.profile(profile)+" "+name);System.out.flush();
            }
            for(int profile=0;profile<2;profile++)for(String name:EXTRA)for(int length:LENGTHS){var input=V67Archive.requested(name,profile);var s=session(name,profile,length,1,PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,null);var stage=s.advance(450);write(name,profile,length,1,"SEARCH_ONLY","ADMISSION",PlacementStrategy.AUTO,BalanceObjective.CENTER_OFFSET,stage,null,input,false);cases++;}
            for(int profile=0;profile<2;profile++)for(int length:LENGTHS)for(var strategy:PlacementStrategy.values())for(var objective:BalanceObjective.values()){
                String name="MIXED15";var input=V67Archive.requested(name,profile);var s=session(name,profile,length,.8,strategy,objective,null);var stage=s.advance(450);write(name,profile,length,.8,"SEARCH_ONLY","ADMISSION",strategy,objective,stage,null,input,false);cases++;}
        }
        System.out.println("PASS comparison cases="+cases+" validated_final="+checked);
    }
}
